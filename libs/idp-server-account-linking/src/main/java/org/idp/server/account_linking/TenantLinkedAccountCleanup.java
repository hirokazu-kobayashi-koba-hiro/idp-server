/*
 * Copyright 2025 Hirokazu Kobayashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.idp.server.account_linking;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.idp.server.account_linking.repository.AccountLinkingSessionCommandRepository;
import org.idp.server.account_linking.repository.AccountLinkingSessionQueryRepository;
import org.idp.server.account_linking.repository.LinkedExternalAccountCommandRepository;
import org.idp.server.account_linking.repository.LinkedExternalAccountQueryRepository;
import org.idp.server.platform.log.LoggerWrapper;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;
import org.idp.server.platform.multi_tenancy.tenant.TenantDeletionStep;

/**
 * Revokes the external tokens a tenant holds and removes the links that held them: in batches
 * through the management API, and whatever is left when the tenant is deleted.
 *
 * <p>Deleting the tenant removes its links and linking sessions through the foreign key cascade,
 * which revokes nothing: the tokens would stay valid at the external IdP with no row left to revoke
 * them from. This does for the whole tenant what deleting a user does for that user.
 *
 * <p>Each link is read under its row lock and removed once its tokens are revoked, a page at a
 * time, so the next page is always the rows still left. Revocation is best effort, as on unlink.
 * Every token takes a call to the external IdP, all within the caller's transaction, so a tenant
 * with more than {@link #DELETION_LIMIT} of them is refused deletion until they have been unlinked
 * in batches ({@link #unlink}).
 */
public class TenantLinkedAccountCleanup implements TenantDeletionStep {

  static final int PAGE_SIZE = 500;

  /**
   * The most links and parked sessions revoked within a tenant deletion. Beyond it the deletion
   * would hold its transaction and a connection open for a call to the external IdP per token.
   */
  static final int DELETION_LIMIT = 100;

  LinkedExternalAccountQueryRepository accountQueryRepository;
  LinkedExternalAccountCommandRepository accountCommandRepository;
  AccountLinkingSessionQueryRepository sessionQueryRepository;
  AccountLinkingSessionCommandRepository sessionCommandRepository;
  LinkedExternalAccountRevoker revoker;
  LoggerWrapper log = LoggerWrapper.getLogger(TenantLinkedAccountCleanup.class);

  public TenantLinkedAccountCleanup(
      LinkedExternalAccountQueryRepository accountQueryRepository,
      LinkedExternalAccountCommandRepository accountCommandRepository,
      AccountLinkingSessionQueryRepository sessionQueryRepository,
      AccountLinkingSessionCommandRepository sessionCommandRepository,
      LinkedExternalAccountRevoker revoker) {
    this.accountQueryRepository = accountQueryRepository;
    this.accountCommandRepository = accountCommandRepository;
    this.sessionQueryRepository = sessionQueryRepository;
    this.sessionCommandRepository = sessionCommandRepository;
    this.revoker = revoker;
  }

  @Override
  public String name() {
    return "linked-external-account-revocation";
  }

  /** The tenant's links and parked sessions, when there are more than a deletion revokes. */
  @Override
  public Map<String, Long> dependents(Tenant tenant) {
    long accounts =
        accountQueryRepository.findTotalCount(tenant, new LinkedExternalAccountQueries());
    long parkedSessions = sessionQueryRepository.countParked(tenant);
    if (accounts + parkedSessions <= DELETION_LIMIT) {
      return Map.of();
    }
    Map<String, Long> dependents = new LinkedHashMap<>();
    dependents.put("linked_external_accounts", accounts);
    dependents.put("parked_account_linking_sessions", parkedSessions);
    return dependents;
  }

  @Override
  public void beforeDeletion(Tenant tenant) {
    cleanup(tenant);
  }

  /** Revokes and removes all of the tenant's links and parked linking sessions. */
  public TenantLinkedAccountCleanupResult cleanup(Tenant tenant) {
    LinkedExternalAccountQueries firstPage = page(null, PAGE_SIZE);
    int accounts = 0;
    int revokedAccounts = 0;
    Removal removal;
    // The page is read again from the start; one that removed nothing would come back unchanged.
    do {
      removal = removeAccounts(tenant, firstPage);
      accounts += removal.removed();
      revokedAccounts += removal.revoked();
    } while (removal.removed() > 0);

    int sessions = 0;
    int revokedSessions = 0;
    do {
      removal = removeParkedSessions(tenant, PAGE_SIZE);
      sessions += removal.removed();
      revokedSessions += removal.revoked();
    } while (removal.removed() > 0);

    if (accounts > 0 || sessions > 0) {
      log.info(
          "Linked external accounts removed before tenant deletion: tenant={}, count={},"
              + " revoked={}, parked_sessions={}, parked_sessions_revoked={}",
          tenant.identifierValue(),
          accounts,
          revokedAccounts,
          sessions,
          revokedSessions);
    }
    return new TenantLinkedAccountCleanupResult(
        accounts, revokedAccounts, sessions, revokedSessions, 0);
  }

  /**
   * Revokes and removes up to {@code maxCount} of the tenant's links, then parked linking sessions
   * with what is left of {@code maxCount}, and says how many remain.
   *
   * <p>With a {@code provider}, only that provider's links. Parked sessions are then left alone:
   * they are the tenant's, not the provider's, and expire within the linking session's lifetime.
   */
  public TenantLinkedAccountCleanupResult unlink(Tenant tenant, String provider, int maxCount) {
    LinkedExternalAccountQueries page = page(provider, maxCount);
    Removal accounts = removeAccounts(tenant, page);
    boolean wholeTenant = provider == null;
    Removal sessions =
        wholeTenant && accounts.removed() < maxCount
            ? removeParkedSessions(tenant, maxCount - accounts.removed())
            : new Removal(0, 0);
    long remaining =
        accountQueryRepository.findTotalCount(tenant, page)
            + (wholeTenant ? sessionQueryRepository.countParked(tenant) : 0);

    log.info(
        "Linked external accounts unlinked in a batch: tenant={}, provider={}, count={},"
            + " revoked={}, parked_sessions={}, parked_sessions_revoked={}, remaining={}",
        tenant.identifierValue(),
        provider,
        accounts.removed(),
        accounts.revoked(),
        sessions.removed(),
        sessions.revoked(),
        remaining);
    return new TenantLinkedAccountCleanupResult(
        accounts.removed(), accounts.revoked(), sessions.removed(), sessions.revoked(), remaining);
  }

  /** How many links and parked sessions there are, with or without a provider. */
  public long count(Tenant tenant, String provider) {
    long accounts = accountQueryRepository.findTotalCount(tenant, page(provider, 1));
    return provider == null ? accounts + sessionQueryRepository.countParked(tenant) : accounts;
  }

  private Removal removeAccounts(Tenant tenant, LinkedExternalAccountQueries page) {
    int removed = 0;
    int revoked = 0;
    for (LinkedExternalAccount listed : accountQueryRepository.findList(tenant, page)) {
      LinkedExternalAccount account = accountQueryRepository.lock(tenant, listed.identifier());
      if (!account.exists()) {
        continue;
      }
      if (revoker.revoke(tenant, account)) {
        revoked++;
      }
      accountCommandRepository.delete(tenant, account);
      removed++;
    }
    return new Removal(removed, revoked);
  }

  private Removal removeParkedSessions(Tenant tenant, int limit) {
    List<AccountLinkingSession> parked = sessionQueryRepository.findParkedList(tenant, limit);
    int revoked = 0;
    for (AccountLinkingSession session : parked) {
      if (revoker.revoke(tenant, session)) {
        revoked++;
      }
      sessionCommandRepository.delete(tenant, session.state());
    }
    return new Removal(parked.size(), revoked);
  }

  private static LinkedExternalAccountQueries page(String provider, int limit) {
    Map<String, String> values = new HashMap<>();
    values.put("limit", String.valueOf(limit));
    if (provider != null) {
      values.put("provider", provider);
    }
    return new LinkedExternalAccountQueries(values);
  }

  /** How many rows one pass removed, and how many of them had every token revoked. */
  record Removal(int removed, int revoked) {}
}
