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
package org.idp.server.platform.multi_tenancy.tenant;

import java.util.Map;

/**
 * Work a feature does before a tenant is deleted.
 *
 * <p>A tenant's rows go with it through foreign key cascades, which do nothing outside this
 * database. A feature holding something that must be undone elsewhere — tokens to revoke at an
 * external IdP — does it here, while the rows still say what to undo.
 */
public interface TenantDeletionStep {

  String name();

  /**
   * What must be removed before the tenant can be deleted, by name, with how many are left; empty
   * when {@link #beforeDeletion} can undo everything within the deletion request.
   *
   * <p>Undoing something elsewhere takes a call per item. A feature holding more than a request can
   * get through names it here, and the deletion is refused until it has been removed in batches.
   */
  default Map<String, Long> dependents(Tenant tenant) {
    return Map.of();
  }

  void beforeDeletion(Tenant tenant);
}
