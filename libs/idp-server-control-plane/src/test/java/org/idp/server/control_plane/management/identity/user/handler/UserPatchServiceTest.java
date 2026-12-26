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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;
import org.idp.server.control_plane.management.identity.user.ManagementEventPublisher;
import org.idp.server.control_plane.management.identity.user.UserManagementContextBuilder;
import org.idp.server.control_plane.management.identity.user.io.UserManagementResponse;
import org.idp.server.control_plane.management.identity.user.io.UserRegistrationRequest;
import org.idp.server.control_plane.management.identity.user.io.UserUpdateRequest;
import org.idp.server.core.openid.identity.User;
import org.idp.server.core.openid.identity.UserIdentifier;
import org.idp.server.core.openid.identity.UserStatus;
import org.idp.server.core.openid.identity.repository.UserCommandRepository;
import org.idp.server.core.openid.identity.repository.UserQueryRepository;
import org.idp.server.core.openid.token.OAuthToken;
import org.idp.server.platform.json.JsonConverter;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;
import org.idp.server.platform.multi_tenancy.tenant.policy.TenantIdentityPolicy;
import org.idp.server.platform.type.RequestAttributes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * #2009: the management PATCH replaces {@code custom_properties} with the map the caller sent, so
 * an empty object clears it. Only an absent key means "leave it as it is".
 */
class UserPatchServiceTest {

  private static final UserIdentifier USER_ID =
      new UserIdentifier("3ec055a8-8000-44a2-8677-e70ebff414e2");

  private final Tenant tenant = mock(Tenant.class);
  private final UserQueryRepository queryRepository = mock(UserQueryRepository.class);
  private final UserCommandRepository commandRepository = mock(UserCommandRepository.class);
  private final UserPatchService service =
      new UserPatchService(
          queryRepository, commandRepository, mock(ManagementEventPublisher.class));

  @BeforeEach
  void setUp() {
    when(tenant.identityPolicyConfig()).thenReturn(TenantIdentityPolicy.defaultPolicy());
    when(queryRepository.get(tenant, USER_ID)).thenReturn(existingUser());
  }

  @Test
  void anEmptyObjectClearsCustomProperties() {
    User saved = patchAndCaptureSaved("{\"custom_properties\":{}}");

    assertEquals(Map.of(), saved.customPropertiesValue());
    assertEquals("existing name", saved.name());
  }

  @Test
  void clearingIsReportedInTheDryRunResponseWithoutSaving() {
    UserManagementResponse response = patch("{\"custom_properties\":{}}", true);

    Map<?, ?> result = (Map<?, ?>) response.contents().get("result");
    Map<?, ?> diff = (Map<?, ?>) response.contents().get("diff");
    Map<String, Object> expectedDiff = new HashMap<>();
    expectedDiff.put("before", Map.of("attr_a", "a", "attr_b", "b"));
    expectedDiff.put("after", null);
    assertFalse(result.containsKey("custom_properties"));
    assertEquals(Map.of("custom_properties", expectedDiff), diff);
    verify(commandRepository, never()).update(any(), any());
  }

  @Test
  void anAbsentKeyKeepsCustomProperties() {
    User saved = patchAndCaptureSaved("{\"name\":\"new name\"}");

    assertEquals(Map.of("attr_a", "a", "attr_b", "b"), saved.customPropertiesValue());
    assertEquals("new name", saved.name());
  }

  @Test
  void aSubsetOfKeysReplacesTheWholeMap() {
    User saved = patchAndCaptureSaved("{\"custom_properties\":{\"attr_b\":\"new\"}}");

    assertEquals(Map.of("attr_b", "new"), saved.customPropertiesValue());
  }

  private User patchAndCaptureSaved(String body) {
    patch(body, false);

    ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
    verify(commandRepository).update(any(), saved.capture());
    return saved.getValue();
  }

  @SuppressWarnings("unchecked")
  private UserManagementResponse patch(String body, boolean dryRun) {
    Map<String, Object> values = JsonConverter.snakeCaseInstance().read(body, Map.class);
    return service.execute(
        mock(UserManagementContextBuilder.class),
        tenant,
        new User(),
        mock(OAuthToken.class),
        new UserUpdateRequest(USER_ID, new UserRegistrationRequest(values)),
        new RequestAttributes(),
        dryRun);
  }

  private static User existingUser() {
    User user = new User();
    user.setSub(USER_ID.value());
    user.setStatus(UserStatus.REGISTERED);
    user.setName("existing name");
    user.setPreferredUsername("existing");
    user.setCustomProperties(new HashMap<>(Map.of("attr_a", "a", "attr_b", "b")));
    return user;
  }
}
