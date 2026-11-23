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
package org.idp.server.control_plane.management.tenant.handler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.Map;
import org.idp.server.control_plane.management.tenant.TenantManagementContextBuilder;
import org.idp.server.control_plane.management.tenant.io.TenantDeleteRequest;
import org.idp.server.control_plane.management.tenant.io.TenantManagementResponse;
import org.idp.server.core.openid.identity.User;
import org.idp.server.core.openid.token.OAuthToken;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;
import org.idp.server.platform.multi_tenancy.tenant.TenantCommandRepository;
import org.idp.server.platform.multi_tenancy.tenant.TenantDeletionSteps;
import org.idp.server.platform.multi_tenancy.tenant.TenantIdentifier;
import org.idp.server.platform.multi_tenancy.tenant.TenantQueryRepository;
import org.idp.server.platform.type.RequestAttributes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TenantDeletionServiceTest {

  static final TenantIdentifier ID = new TenantIdentifier("67e7eae6-62b0-4500-9eff-87459f63fc66");

  TenantQueryRepository tenantQuery = mock(TenantQueryRepository.class);
  TenantCommandRepository tenantCommand = mock(TenantCommandRepository.class);
  TenantDeletionSteps steps = mock(TenantDeletionSteps.class);
  TenantDeletionService service = new TenantDeletionService(tenantQuery, tenantCommand, steps);
  Tenant tenant = mock(Tenant.class);

  @BeforeEach
  void setUp() {
    when(tenant.exists()).thenReturn(true);
    when(tenantQuery.findWithDisabled(eq(ID), anyBoolean())).thenReturn(tenant);
  }

  TenantManagementResponse execute(boolean dryRun) {
    return service.execute(
        mock(TenantManagementContextBuilder.class),
        mock(Tenant.class),
        new User(),
        mock(OAuthToken.class),
        new TenantDeleteRequest(ID),
        new RequestAttributes(),
        dryRun);
  }

  @Test
  void refusesWhileAFeatureHoldsMoreThanTheDeletionUndoes() {
    when(steps.dependents(tenant)).thenReturn(Map.of("linked_external_accounts", 101L));

    TenantManagementResponse response = execute(false);

    assertEquals(409, response.statusCode());
    assertEquals("conflict", response.contents().get("error"));
    assertEquals(101L, response.contents().get("linked_external_accounts"));
    verify(steps, never()).runBefore(any());
    verify(tenantCommand, never()).delete(any());
  }

  @Test
  void aDryRunIsRefusedTheSameWay() {
    when(steps.dependents(tenant)).thenReturn(Map.of("linked_external_accounts", 101L));

    assertEquals(409, execute(true).statusCode());
  }

  @Test
  void deletesOnceNothingIsLeftToRemoveFirst() {
    when(steps.dependents(tenant)).thenReturn(Map.of());

    TenantManagementResponse response = execute(false);

    assertEquals(204, response.statusCode());
    verify(steps).runBefore(tenant);
    verify(tenantCommand).delete(ID);
  }
}
