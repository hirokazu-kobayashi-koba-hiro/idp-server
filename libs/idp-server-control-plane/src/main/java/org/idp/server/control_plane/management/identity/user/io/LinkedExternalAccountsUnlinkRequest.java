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
package org.idp.server.control_plane.management.identity.user.io;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.idp.server.control_plane.management.identity.user.handler.UserManagementRequest;

/**
 * Which of the tenant's linked external accounts to unlink in one batch, and how many at most.
 *
 * <p>{@code provider} narrows the batch to one provider's links; without it, the whole tenant's
 * links and then its parked linking sessions. {@code max_count} is between 1 and 1000, 100 when
 * absent.
 */
public class LinkedExternalAccountsUnlinkRequest implements UserManagementRequest {

  public static final int DEFAULT_MAX_COUNT = 100;
  public static final int MAX_MAX_COUNT = 1000;

  Map<String, Object> values;

  public LinkedExternalAccountsUnlinkRequest(Map<String, Object> values) {
    this.values = Objects.requireNonNullElseGet(values, HashMap::new);
  }

  public boolean hasProvider() {
    return values.get("provider") != null;
  }

  /** Whether {@code provider}, when given, is a non-blank string. */
  public boolean isProviderValid() {
    return !hasProvider() || (values.get("provider") instanceof String text && !text.isBlank());
  }

  /** The provider, or {@code null} for the whole tenant. */
  public String provider() {
    return hasProvider() ? (String) values.get("provider") : null;
  }

  /** Whether {@code max_count}, when given, is an integer between 1 and 1000. */
  public boolean isMaxCountValid() {
    Object value = values.get("max_count");
    return value == null
        || ((value instanceof Integer || value instanceof Long)
            && ((Number) value).longValue() >= 1
            && ((Number) value).longValue() <= MAX_MAX_COUNT);
  }

  public int maxCount() {
    Object value = values.get("max_count");
    return value == null ? DEFAULT_MAX_COUNT : ((Number) value).intValue();
  }

  @Override
  public Map<String, Object> toMap() {
    return new HashMap<>(values);
  }
}
