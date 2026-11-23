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

package org.idp.server.account_linking.handler;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.idp.server.account_linking.*;
import org.idp.server.account_linking.io.AccountLinkingCompleteRequest;
import org.idp.server.account_linking.io.AccountLinkingResult;
import org.idp.server.account_linking.repository.AccountLinkingSessionCommandRepository;
import org.idp.server.account_linking.repository.AccountLinkingSessionQueryRepository;
import org.idp.server.account_linking.repository.LinkedExternalAccountCommandRepository;
import org.idp.server.account_linking.repository.LinkedExternalAccountQueryRepository;
import org.idp.server.core.openid.identity.User;
import org.idp.server.core.openid.identity.UserIdentifier;
import org.idp.server.core.openid.oauth.type.oauth.RequestedClientId;
import org.idp.server.core.openid.token.OAuthToken;
import org.idp.server.federation.sso.oidc.OidcSsoConfiguration;
import org.idp.server.platform.crypto.SealedData;
import org.idp.server.platform.datasource.SqlDuplicateKeyException;
import org.idp.server.platform.json.JsonConverter;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;
import org.idp.server.platform.multi_tenancy.tenant.TenantIdentifier;
import org.junit.jupiter.api.Test;

class AccountLinkingCompleteHandlerTest {

  static final String TENANT_ID = "33333333-3333-3333-3333-333333333333";
  static final Tenant TENANT =
      new Tenant() {
        @Override
        public TenantIdentifier identifier() {
          return new TenantIdentifier(TENANT_ID);
        }

        @Override
        public String identifierValue() {
          return TENANT_ID;
        }
      };
  static final UserIdentifier OWNER = new UserIdentifier("11111111-1111-1111-1111-111111111111");
  static final ExternalIdpProvider PROVIDER = new ExternalIdpProvider("google");
  static final RequestedClientId CLIENT = new RequestedClientId("rp-client");
  static final AccountLinkingState STATE = new AccountLinkingState("state-value");

  static class Sessions
      implements AccountLinkingSessionQueryRepository, AccountLinkingSessionCommandRepository {
    Map<String, AccountLinkingSession> rows = new HashMap<>();
    int claims;

    @Override
    public AccountLinkingSession find(Tenant tenant, AccountLinkingState state) {
      return rows.getOrDefault(state.value(), new AccountLinkingSession());
    }

    @Override
    public List<AccountLinkingSession> findList(Tenant tenant, UserIdentifier userIdentifier) {
      return List.copyOf(rows.values());
    }

    @Override
    public List<AccountLinkingSession> findParkedList(Tenant tenant, int limit) {
      return rows.values().stream().filter(s -> s.status().isParked()).limit(limit).toList();
    }

    @Override
    public long countParked(Tenant tenant) {
      return rows.values().stream().filter(s -> s.status().isParked()).count();
    }

    @Override
    public void register(Tenant tenant, AccountLinkingSession session) {
      rows.put(session.state().value(), session);
    }

    @Override
    public boolean claim(
        Tenant tenant,
        AccountLinkingState state,
        AccountLinkingSessionStatus from,
        AccountLinkingSessionStatus to,
        LocalDateTime now) {
      claims++;
      return rows.containsKey(state.value()) && rows.get(state.value()).status() == from;
    }

    @Override
    public void update(Tenant tenant, AccountLinkingSession session) {}

    @Override
    public void delete(Tenant tenant, AccountLinkingState state) {
      rows.remove(state.value());
    }

    @Override
    public void deleteAll(Tenant tenant, UserIdentifier userIdentifier) {}
  }

  static class Accounts
      implements LinkedExternalAccountQueryRepository, LinkedExternalAccountCommandRepository {
    List<LinkedExternalAccount> rows = new ArrayList<>();
    boolean otherUserHolds;
    RuntimeException registerFailure;
    int updates;

    @Override
    public List<LinkedExternalAccount> findList(Tenant tenant, UserIdentifier userIdentifier) {
      return rows;
    }

    @Override
    public LinkedExternalAccount find(
        Tenant tenant, UserIdentifier userIdentifier, AccountAlias alias) {
      return rows.stream()
          .filter(it -> it.accountAlias().equals(alias))
          .findFirst()
          .orElse(new LinkedExternalAccount());
    }

    @Override
    public List<LinkedExternalAccount> findList(
        Tenant tenant, LinkedExternalAccountQueries queries) {
      return rows;
    }

    @Override
    public long findTotalCount(Tenant tenant, LinkedExternalAccountQueries queries) {
      return rows.size();
    }

    @Override
    public long countByDataKey(Tenant tenant, String dataKeyId) {
      return rows.size();
    }

    @Override
    public LinkedExternalAccount find(Tenant tenant, LinkedExternalAccountIdentifier identifier) {
      return new LinkedExternalAccount();
    }

    @Override
    public LinkedExternalAccount lock(Tenant tenant, LinkedExternalAccountIdentifier identifier) {
      return new LinkedExternalAccount();
    }

    @Override
    public LinkedExternalAccount findByUserAndFederatedUser(
        Tenant tenant,
        UserIdentifier userIdentifier,
        ExternalIdpProvider provider,
        String federatedUserId) {
      return rows.stream()
          .filter(it -> it.provider().equals(provider))
          .filter(it -> federatedUserId.equals(it.federatedUserId()))
          .findFirst()
          .orElse(new LinkedExternalAccount());
    }

    @Override
    public boolean existsForOtherUser(
        Tenant tenant,
        UserIdentifier userIdentifier,
        ExternalIdpProvider provider,
        String federatedUserId) {
      return otherUserHolds;
    }

    @Override
    public LinkedExternalAccount lock(
        Tenant tenant, UserIdentifier userIdentifier, AccountAlias alias) {
      return find(tenant, userIdentifier, alias);
    }

    @Override
    public void register(Tenant tenant, LinkedExternalAccount account) {
      if (registerFailure != null) {
        throw registerFailure;
      }
      rows.add(account);
    }

    @Override
    public void update(Tenant tenant, LinkedExternalAccount account) {
      rows.replaceAll(it -> it.accountAlias().equals(account.accountAlias()) ? account : it);
      updates++;
    }

    @Override
    public void delete(Tenant tenant, LinkedExternalAccount account) {
      rows.remove(account);
    }

    @Override
    public void deleteAll(Tenant tenant, UserIdentifier userIdentifier) {}
  }

  /** Reject on duplicates, the default policy; one account per user unless told otherwise. */
  static class Resolver extends AccountLinkingConfigurationResolver {
    Map<String, Object> linking = new HashMap<>();

    Resolver() {
      super(null);
    }

    @Override
    public AccountLinkingProviderConfiguration resolve(
        Tenant tenant, ExternalIdpProvider provider) {
      return new AccountLinkingProviderConfiguration(
          new OidcSsoConfiguration(),
          JsonConverter.snakeCaseInstance().read(linking, AccountLinkingConfiguration.class));
    }
  }

  /** Records the re-links whose replaced tokens it was asked to revoke. */
  static class RecordingRevoker extends LinkedExternalAccountRevoker {
    List<LinkedExternalAccount[]> replaced = new ArrayList<>();

    RecordingRevoker() {
      super(null, null, null);
    }

    @Override
    public boolean revokeReplaced(
        Tenant tenant, LinkedExternalAccount replaced, LinkedExternalAccount renewed) {
      this.replaced.add(new LinkedExternalAccount[] {replaced, renewed});
      return true;
    }
  }

  Sessions sessions = new Sessions();
  Accounts accounts = new Accounts();
  Resolver resolver = new Resolver();
  RecordingRevoker revoker = new RecordingRevoker();
  AccountLinkingCompleteHandler handler =
      new AccountLinkingCompleteHandler(
          sessions,
          sessions,
          accounts,
          resolver,
          new AccountLinkingPreparationService(accounts),
          revoker);

  void allowMultipleAccounts() {
    resolver.linking.put("multiple_accounts", true);
  }

  void revokeOnRelink() {
    resolver.linking.put("revoke_on_relink", true);
  }

  void parkSession(String federatedUserId) {
    parkSession(federatedUserId, "dek");
  }

  /** The key id stands in for the tokens: each link brings its own. */
  void parkSession(String federatedUserId, String encryptionKeyId) {
    sessions.register(
        TENANT,
        new AccountLinkingSession.Builder()
            .state(STATE)
            .tenantIdentifier(new TenantIdentifier(TENANT_ID))
            .userIdentifier(OWNER)
            .requestedClientId(CLIENT)
            .provider(PROVIDER)
            .redirectUri("https://rp.example.com/linking/callback")
            .codeVerifier("code-verifier")
            .status(AccountLinkingSessionStatus.PARKED)
            .expiresAt(LocalDateTime.now().plusMinutes(15))
            .parkedCredentials(
                new ParkedCredentials.Builder()
                    .federatedUserId(federatedUserId)
                    .grantedScope("openid")
                    .encryptedAccessToken(new SealedData())
                    .encryptionKeyId(encryptionKeyId)
                    .build())
            .build());
  }

  AccountLinkingResult complete() {
    OAuthToken token =
        new OAuthToken() {
          @Override
          public RequestedClientId requestedClientId() {
            return CLIENT;
          }
        };
    return handler.handle(
        new AccountLinkingCompleteRequest(TENANT, STATE, new User().setSub(OWNER.value()), token));
  }

  @Test
  void theOneLinkToAProviderIsMarkedAsSuchAndKeepsARandomAlias() {
    parkSession("federated-sub");

    assertFalse(complete().isError());

    LinkedExternalAccount linked = accounts.rows.getFirst();
    assertTrue(linked.isSingleAccount());
    assertTrue(linked.accountAlias().value().matches("google-[a-z0-9]{8}"));
  }

  @Test
  void aNewAliasAfterUnlinkingTellsAnRpThatTheAccountMayHaveChanged() {
    parkSession("federated-sub");
    assertFalse(complete().isError());
    AccountAlias first = accounts.rows.getFirst().accountAlias();

    accounts.rows.clear();
    parkSession("another-federated-sub");
    assertFalse(complete().isError());

    assertNotEquals(first, accounts.rows.getFirst().accountAlias());
  }

  @Test
  void linkingAgainIsRefusedWhileSeveralAccountsOfTheProviderAreLinked() {
    // Left from when the provider still allowed several: which one to renew cannot be told.
    for (String alias : List.of("google-aaaaaaaa", "google-bbbbbbbb")) {
      accounts.rows.add(
          new LinkedExternalAccount.Builder()
              .userIdentifier(OWNER)
              .provider(PROVIDER)
              .accountAlias(new AccountAlias(alias))
              .build());
    }
    parkSession(null);

    AccountLinkingResult result = complete();

    assertEquals(409, result.statusCode());
    assertEquals(0, accounts.updates);
  }

  @Test
  void theLinkOfTheSameAccountIsRenewedAmongSeveralLeftFromBefore() {
    for (String[] row :
        new String[][] {
          {"google-aaaaaaaa", "another-federated-sub"}, {"google-bbbbbbbb", "federated-sub"}
        }) {
      accounts.rows.add(
          new LinkedExternalAccount.Builder()
              .identifier(new LinkedExternalAccountIdentifier(UUID.randomUUID().toString()))
              .userIdentifier(OWNER)
              .provider(PROVIDER)
              .accountAlias(new AccountAlias(row[0]))
              .federatedUserId(row[1])
              .build());
    }
    parkSession("federated-sub");

    assertFalse(complete().isError());

    assertEquals(2, accounts.rows.size());
    assertEquals(1, accounts.updates);
  }

  @Test
  void linkingTheSameAccountAgainRenewsTheOneLink() {
    parkSession("federated-sub");
    assertFalse(complete().isError());

    parkSession("federated-sub");
    assertFalse(complete().isError());

    assertEquals(1, accounts.rows.size());
    assertEquals(1, accounts.updates);
  }

  @Test
  void linkingAgainWithoutAnIdentifierRenewsTheOneLink() {
    // A plain OAuth 2.0 delegation names no account; linking again is taken as renewing it.
    parkSession(null);
    assertFalse(complete().isError());

    parkSession(null);
    assertFalse(complete().isError());

    assertEquals(1, accounts.rows.size());
    assertEquals(1, accounts.updates);
  }

  @Test
  void linkingAnotherAccountWhileOneIsLinkedIsRefused() {
    parkSession("federated-sub");
    assertFalse(complete().isError());

    parkSession("another-federated-sub");
    AccountLinkingResult result = complete();

    assertTrue(result.isError());
    assertEquals(409, result.statusCode());
    assertEquals(1, accounts.rows.size());
    assertEquals(0, accounts.updates);
    assertTrue(sessions.find(TENANT, STATE).exists());
  }

  @Test
  void anotherAccountIsAddedWhenSeveralAreAllowed() {
    allowMultipleAccounts();
    accounts.rows.add(
        new LinkedExternalAccount.Builder()
            .userIdentifier(OWNER)
            .provider(PROVIDER)
            .accountAlias(new AccountAlias("google-aaaaaaaa"))
            .federatedUserId("federated-sub")
            .build());
    parkSession("another-federated-sub");

    assertFalse(complete().isError());

    assertEquals(2, accounts.rows.size());
    assertFalse(accounts.rows.getLast().isSingleAccount());
  }

  @Test
  void anotherUsersExternalAccountIsRefusedAmongSeveralByDefault() {
    allowMultipleAccounts();
    accounts.otherUserHolds = true;
    parkSession("federated-sub");

    AccountLinkingResult result = complete();

    assertEquals(409, result.statusCode());
    assertEquals("account_already_linked", result.contents().get("error"));
    assertTrue(accounts.rows.isEmpty());
  }

  @Test
  void anotherUsersExternalAccountIsAddedAmongSeveralWhenTheProviderAllowsIt() {
    allowMultipleAccounts();
    resolver.linking.put("duplicate_link_policy", "allow");
    accounts.otherUserHolds = true;
    parkSession("federated-sub");

    assertFalse(complete().isError());

    assertEquals(1, accounts.rows.size());
  }

  void holdLinks(String... federatedUserIds) {
    for (int i = 0; i < federatedUserIds.length; i++) {
      accounts.rows.add(
          new LinkedExternalAccount.Builder()
              .identifier(new LinkedExternalAccountIdentifier(UUID.randomUUID().toString()))
              .userIdentifier(OWNER)
              .provider(PROVIDER)
              .accountAlias(new AccountAlias("google-" + i))
              .federatedUserId(federatedUserIds[i])
              .build());
    }
  }

  @Test
  void anotherAccountIsRefusedOnceAsManyAsAllowedAreLinked() {
    allowMultipleAccounts();
    resolver.linking.put("max_accounts", 2);
    holdLinks("sub-a", "sub-b");
    parkSession("sub-c");

    AccountLinkingResult result = complete();

    assertEquals(409, result.statusCode());
    assertEquals("account_limit_reached", result.contents().get("error"));
    assertEquals(2, accounts.rows.size());
    // Left awaiting completion: unlinking one and sending the same state again goes through.
    assertEquals(AccountLinkingSessionStatus.PARKED, sessions.find(TENANT, STATE).status());
  }

  @Test
  void aLinkWithoutAnIdentifierCountsTowardTheLimit() {
    allowMultipleAccounts();
    resolver.linking.put("max_accounts", 1);
    parkSession(null);
    assertFalse(complete().isError());

    parkSession(null);
    AccountLinkingResult result = complete();

    assertEquals("account_limit_reached", result.contents().get("error"));
    assertEquals(1, accounts.rows.size());
  }

  @Test
  void anAccountAlreadyLinkedIsRenewedAtTheLimit() {
    allowMultipleAccounts();
    resolver.linking.put("max_accounts", 2);
    holdLinks("sub-a", "sub-b");
    parkSession("sub-b");

    assertFalse(complete().isError());

    assertEquals(2, accounts.rows.size());
    assertEquals(1, accounts.updates);
  }

  @Test
  void everyLinkWithoutAnIdentifierIsAddedAmongSeveral() {
    // Nothing to compare: neither a re-link nor the duplicate policy can be recognised.
    allowMultipleAccounts();
    accounts.otherUserHolds = true;
    parkSession(null);
    assertFalse(complete().isError());

    parkSession(null);
    assertFalse(complete().isError());

    assertEquals(2, accounts.rows.size());
    assertEquals(0, accounts.updates);
  }

  @Test
  void anotherUsersExternalAccountIsRefusedWhenItWouldRenewALinkThatNamesNoAccount() {
    // The one link was made while the provider named no account (no userinfo yet). Linking now
    // brings an account another user has linked: the duplicate policy still applies.
    accounts.rows.add(
        new LinkedExternalAccount.Builder()
            .identifier(new LinkedExternalAccountIdentifier(UUID.randomUUID().toString()))
            .userIdentifier(OWNER)
            .provider(PROVIDER)
            .accountAlias(new AccountAlias("google-aaaaaaaa"))
            .build());
    accounts.otherUserHolds = true;
    parkSession("federated-sub");

    AccountLinkingResult result = complete();

    assertEquals(409, result.statusCode());
    assertEquals("account_already_linked", result.contents().get("error"));
    assertEquals(0, accounts.updates);
  }

  @Test
  void aLinkThatNamesNoAccountLearnsItWhenTheProviderAllowsTheDuplicate() {
    resolver.linking.put("duplicate_link_policy", "allow");
    accounts.rows.add(
        new LinkedExternalAccount.Builder()
            .identifier(new LinkedExternalAccountIdentifier(UUID.randomUUID().toString()))
            .userIdentifier(OWNER)
            .provider(PROVIDER)
            .accountAlias(new AccountAlias("google-aaaaaaaa"))
            .build());
    accounts.otherUserHolds = true;
    parkSession("federated-sub");

    assertFalse(complete().isError());

    assertEquals(1, accounts.updates);
    assertEquals("federated-sub", accounts.rows.getFirst().federatedUserId());
    assertEquals("google-aaaaaaaa", accounts.rows.getFirst().accountAlias().value());
  }

  @Test
  void aliasesAreNeverReusedAfterUnlinking() {
    allowMultipleAccounts();
    parkSession(null);
    AccountLinkingResult first = complete();
    assertFalse(first.isError());
    AccountAlias firstAlias = accounts.rows.getFirst().accountAlias();

    // Unlink it, then link again: the new link must not take the old name, or an RP that kept it
    // would be handed another account's tokens.
    accounts.rows.clear();
    parkSession(null);
    assertFalse(complete().isError());
    AccountAlias second = accounts.rows.getFirst().accountAlias();

    assertNotEquals(firstAlias, second);
    assertTrue(second.value().matches("google-[a-z0-9]{8}"), second.value());
  }

  @Test
  void aRejectedLinkLeavesTheSessionUnspent() {
    accounts.otherUserHolds = true;
    parkSession("federated-sub");

    AccountLinkingResult result = complete();

    assertTrue(result.isError());
    assertEquals(409, result.statusCode());
    assertEquals(0, sessions.claims);
    assertTrue(sessions.find(TENANT, STATE).exists());
  }

  @Test
  void aFailureAfterClaimingIsRethrownSoTheTransactionRollsBack() {
    accounts.registerFailure = new SqlDuplicateKeyException("duplicate");
    parkSession(null);

    assertThrows(SqlDuplicateKeyException.class, this::complete);
  }

  @Test
  void linkingAgainRevokesTheReplacedTokensWhenTheProviderIsSetTo() {
    revokeOnRelink();
    parkSession("federated-sub", "old-dek");
    assertFalse(complete().isError());

    parkSession("federated-sub", "new-dek");
    assertFalse(complete().isError());

    assertEquals(1, revoker.replaced.size());
    assertEquals("old-dek", revoker.replaced.getFirst()[0].encryptionKeyId());
    assertEquals("new-dek", revoker.replaced.getFirst()[1].encryptionKeyId());
    assertEquals("new-dek", accounts.rows.getFirst().encryptionKeyId());
  }

  @Test
  void linkingAgainLeavesTheReplacedTokensByDefault() {
    parkSession("federated-sub");
    assertFalse(complete().isError());

    parkSession("federated-sub");
    assertFalse(complete().isError());

    assertTrue(revoker.replaced.isEmpty());
  }

  @Test
  void aNewLinkHasNothingToRevoke() {
    revokeOnRelink();
    parkSession("federated-sub");

    assertFalse(complete().isError());

    assertTrue(revoker.replaced.isEmpty());
  }

  @Test
  void aRefusedLinkRevokesNothing() {
    revokeOnRelink();
    parkSession("federated-sub");
    assertFalse(complete().isError());

    parkSession("another-federated-sub");
    assertTrue(complete().isError());

    assertTrue(revoker.replaced.isEmpty());
  }

  @Test
  void linkingTheSameAccountAgainRevokesItsReplacedTokensWhenSeveralAreAllowed() {
    allowMultipleAccounts();
    revokeOnRelink();
    parkSession("federated-sub", "old-dek");
    assertFalse(complete().isError());

    parkSession("federated-sub", "new-dek");
    assertFalse(complete().isError());

    assertEquals(1, accounts.rows.size());
    assertEquals(1, revoker.replaced.size());
    assertEquals("old-dek", revoker.replaced.getFirst()[0].encryptionKeyId());
  }
}
