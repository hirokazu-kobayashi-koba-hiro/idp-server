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
package org.idp.server.control_plane.management.identity.user.handler;

import java.util.HashMap;
import java.util.Map;
import org.idp.server.account_linking.TenantLinkedAccountCleanup;
import org.idp.server.account_linking.TenantLinkedAccountCleanupResult;
import org.idp.server.control_plane.management.identity.user.UserManagementContextBuilder;
import org.idp.server.control_plane.management.identity.user.io.LinkedExternalAccountsUnlinkRequest;
import org.idp.server.control_plane.management.identity.user.io.UserManagementResponse;
import org.idp.server.control_plane.management.identity.user.io.UserManagementStatus;
import org.idp.server.control_plane.management.identity.user.validator.LinkedExternalAccountsUnlinkRequestValidator;
import org.idp.server.core.openid.identity.User;
import org.idp.server.core.openid.token.OAuthToken;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;
import org.idp.server.platform.type.RequestAttributes;

/**
 * Unlinks a batch of the tenant's linked external accounts, revoking their tokens at the external
 * IdP, for an administrator.
 *
 * <p>Called until nothing remains: to empty a tenant holding more links than its deletion revokes,
 * or a provider before its configuration is removed. Each call is one transaction of at most {@code
 * max_count} calls to the external IdP, so what it removed stays removed if a later one fails. No
 * security event per link is published; the audit log records each call.
 */
public class LinkedExternalAccountsUnlinkService
    implements UserManagementService<LinkedExternalAccountsUnlinkRequest> {

  TenantLinkedAccountCleanup cleanup;

  public LinkedExternalAccountsUnlinkService(TenantLinkedAccountCleanup cleanup) {
    this.cleanup = cleanup;
  }

  @Override
  public UserManagementResponse execute(
      UserManagementContextBuilder builder,
      Tenant tenant,
      User operator,
      OAuthToken oAuthToken,
      LinkedExternalAccountsUnlinkRequest request,
      RequestAttributes requestAttributes,
      boolean dryRun) {

    new LinkedExternalAccountsUnlinkRequestValidator(request).validate();

    if (dryRun) {
      Map<String, Object> response = new HashMap<>();
      response.put("message", "Linked external accounts would be unlinked");
      response.put("remaining", cleanup.count(tenant, request.provider()));
      response.put("max_count", request.maxCount());
      response.put("dry_run", true);
      return new UserManagementResponse(UserManagementStatus.OK, response);
    }

    TenantLinkedAccountCleanupResult result =
        cleanup.unlink(tenant, request.provider(), request.maxCount());
    return new UserManagementResponse(UserManagementStatus.OK, result.toMap());
  }
}
