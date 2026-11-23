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

package org.idp.server.account_linking.repository;

import java.util.List;
import org.idp.server.account_linking.AccountLinkingSession;
import org.idp.server.account_linking.AccountLinkingState;
import org.idp.server.core.openid.identity.UserIdentifier;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;

public interface AccountLinkingSessionQueryRepository {

  AccountLinkingSession find(Tenant tenant, AccountLinkingState state);

  /** Every linking session the user started, in any status. */
  List<AccountLinkingSession> findList(Tenant tenant, UserIdentifier userIdentifier);

  /**
   * Up to {@code limit} of the tenant's parked sessions, the only ones holding tokens of their own.
   */
  List<AccountLinkingSession> findParkedList(Tenant tenant, int limit);

  /** How many of the tenant's sessions are parked. */
  long countParked(Tenant tenant);
}
