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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.idp.server.account_linking.TenantLinkedAccountCleanup;
import org.idp.server.account_linking.TenantLinkedAccountCleanupResult;
import org.idp.server.control_plane.management.exception.InvalidRequestException;
import org.idp.server.control_plane.management.identity.user.UserManagementContextBuilder;
import org.idp.server.control_plane.management.identity.user.io.LinkedExternalAccountsUnlinkRequest;
import org.idp.server.control_plane.management.identity.user.io.UserManagementResponse;
import org.idp.server.core.openid.identity.User;
import org.idp.server.core.openid.token.OAuthToken;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;
import org.idp.server.platform.type.RequestAttributes;
import org.junit.jupiter.api.Test;

class LinkedExternalAccountsUnlinkServiceTest {

  Tenant tenant = mock(Tenant.class);
  TenantLinkedAccountCleanup cleanup = mock(TenantLinkedAccountCleanup.class);
  LinkedExternalAccountsUnlinkService service = new LinkedExternalAccountsUnlinkService(cleanup);

  UserManagementResponse execute(Map<String, Object> body, boolean dryRun) {
    return service.execute(
        mock(UserManagementContextBuilder.class),
        tenant,
        new User(),
        mock(OAuthToken.class),
        new LinkedExternalAccountsUnlinkRequest(body),
        new RequestAttributes(),
        dryRun);
  }

  @Test
  void unlinksOneBatchOfTheWholeTenantByDefault() {
    when(cleanup.unlink(tenant, null, 100))
        .thenReturn(new TenantLinkedAccountCleanupResult(100, 98, 0, 0, 900));

    UserManagementResponse response = execute(null, false);

    assertEquals(200, response.statusCode());
    assertEquals(100, response.contents().get("unlinked"));
    assertEquals(98, response.contents().get("revoked"));
    assertEquals(900L, response.contents().get("remaining"));
  }

  @Test
  void narrowsTheBatchToTheProviderAndMaxCount() {
    when(cleanup.unlink(tenant, "google", 1000))
        .thenReturn(new TenantLinkedAccountCleanupResult(3, 3, 0, 0, 0));

    UserManagementResponse response =
        execute(Map.of("provider", "google", "max_count", 1000), false);

    assertEquals(3, response.contents().get("unlinked"));
    assertEquals(0L, response.contents().get("remaining"));
  }

  @Test
  void aDryRunCountsAndChangesNothing() {
    when(cleanup.count(tenant, null)).thenReturn(1234L);

    UserManagementResponse response = execute(Map.of("max_count", 10), true);

    assertEquals(200, response.statusCode());
    assertEquals(1234L, response.contents().get("remaining"));
    assertEquals(true, response.contents().get("dry_run"));
    verify(cleanup, never()).unlink(any(), any(), anyInt());
  }

  @Test
  void refusesAMalformedRequestBeforeTouchingAnything() {
    Map<String, Object> body = new HashMap<>();
    body.put("provider", " ");
    body.put("max_count", "100");

    InvalidRequestException exception =
        assertThrows(InvalidRequestException.class, () -> execute(body, false));

    assertEquals(
        List.of(
            "provider must be a non-blank string.", "max_count must be an integer from 1 to 1000."),
        exception.errorMessages());
    verifyNoInteractions(cleanup);
  }

  @Test
  void refusesAMaxCountOutOfRange() {
    assertThrows(InvalidRequestException.class, () -> execute(Map.of("max_count", 0), false));
    assertThrows(InvalidRequestException.class, () -> execute(Map.of("max_count", 1001), false));
  }
}
