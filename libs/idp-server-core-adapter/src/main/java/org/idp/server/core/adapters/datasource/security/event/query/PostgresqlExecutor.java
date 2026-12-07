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

package org.idp.server.core.adapters.datasource.security.event.query;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.idp.server.platform.datasource.SqlExecutor;
import org.idp.server.platform.json.JsonNestingBuilder;
import org.idp.server.platform.multi_tenancy.tenant.Tenant;
import org.idp.server.platform.security.SecurityEventQueries;
import org.idp.server.platform.security.event.SecurityEventIdentifier;

public class PostgresqlExecutor implements SecurityEventSqlExecutor {

  @Override
  public Map<String, String> selectCount(Tenant tenant, SecurityEventQueries queries) {
    SqlExecutor sqlExecutor = new SqlExecutor();
    String selectSql = """
            SELECT 1 FROM security_event
            """;
    StringBuilder sql = new StringBuilder(selectSql).append(" WHERE tenant_id = ?::uuid");
    List<Object> params = new ArrayList<>();
    params.add(tenant.identifierValue());

    if (queries.hasFrom() && queries.hasTo()) {
      sql.append(" AND created_at BETWEEN ? AND ?");
      params.add(queries.from());
      params.add(queries.to());
    } else if (queries.hasFrom()) {
      sql.append(" AND created_at >= ?");
      params.add(queries.from());
    } else if (queries.hasTo()) {
      sql.append(" AND created_at <= ?");
      params.add(queries.to());
    }

    if (queries.hasId()) {
      sql.append(" AND id = ?::uuid");
      params.add(queries.idAsUuid());
    }

    if (queries.hasClientId()) {
      sql.append(" AND client_id = ?");
      params.add(queries.clientId());
    }

    if (queries.hasUserId()) {
      sql.append(" AND user_id = ?::uuid");
      params.add(queries.userIdAsUuid());
    }

    if (queries.hasExternalUserId()) {
      sql.append(" AND external_user_id = ?");
      params.add(queries.externalUserId());
    }

    if (queries.hasUserName()) {
      sql.append(" AND user_name LIKE ?");
      params.add("%" + queries.userName() + "%");
    }

    if (queries.hasEventType()) {
      List<String> eventTypes = queries.eventTypes();
      if (!eventTypes.isEmpty()) {
        if (eventTypes.size() == 1) {
          sql.append(" AND type = ?");
          params.add(eventTypes.get(0));
        } else {
          sql.append(" AND type IN (");
          sql.append(String.join(",", Collections.nCopies(eventTypes.size(), "?")));
          sql.append(")");
          params.addAll(eventTypes);
        }
      }
    }

    if (queries.hasIpAddress()) {
      sql.append(" AND ip_address = ?::inet");
      params.add(queries.ipAddress());
    }

    if (queries.hasUserAgent()) {
      sql.append(" AND user_agent LIKE ?");
      params.add("%" + queries.userAgent() + "%");
    }

    if (queries.hasDetails()) {
      for (Map.Entry<String, String> entry : queries.details().entrySet()) {
        String key = entry.getKey();
        String value = entry.getValue();
        // Use @> so the GIN index on detail can be used. Dotted keys (e.g.
        // `user.sub`) are expanded into a nested JSON object so containment
        // matches values stored at the corresponding path.
        sql.append(" AND detail @> ?::jsonb");
        params.add(JsonNestingBuilder.buildNestedObjectJson(key, value));
      }
    }

    if (queries.hasLooseDetails()) {
      for (Map.Entry<String, String> entry : queries.looseDetails().entrySet()) {
        String key = entry.getKey();
        String value = entry.getValue();
        // Opt-in (details_any.*) type-flexible match: string leaf OR, when the
        // value parses as a JSON scalar, the typed leaf. Both sides use @> so the
        // GIN index still applies (BitmapOr of the two index scans).
        String stringJson = JsonNestingBuilder.buildNestedObjectJson(key, value);
        Optional<String> typedJson = JsonNestingBuilder.buildTypedNestedObjectJson(key, value);
        if (typedJson.isPresent()) {
          sql.append(" AND (detail @> ?::jsonb OR detail @> ?::jsonb)");
          params.add(stringJson);
          params.add(typedJson.get());
        } else {
          sql.append(" AND detail @> ?::jsonb");
          params.add(stringJson);
        }
      }
    }

    String countSql = "SELECT COUNT(*) FROM (" + sql.toString() + " LIMIT 1000001) t";
    return sqlExecutor.selectOne(countSql, params);
  }

  @Override
  public List<Map<String, String>> selectList(Tenant tenant, SecurityEventQueries queries) {
    SqlExecutor sqlExecutor = new SqlExecutor();

    StringBuilder sql = new StringBuilder(selectSql).append(" WHERE tenant_id = ?::uuid");
    List<Object> params = new ArrayList<>();
    params.add(tenant.identifierValue());

    if (queries.hasFrom() && queries.hasTo()) {
      sql.append(" AND created_at BETWEEN ? AND ?");
      params.add(queries.from());
      params.add(queries.to());
    } else if (queries.hasFrom()) {
      sql.append(" AND created_at >= ?");
      params.add(queries.from());
    } else if (queries.hasTo()) {
      sql.append(" AND created_at <= ?");
      params.add(queries.to());
    }

    if (queries.hasId()) {
      sql.append(" AND id = ?::uuid");
      params.add(queries.idAsUuid());
    }

    if (queries.hasClientId()) {
      sql.append(" AND client_id = ?");
      params.add(queries.clientId());
    }

    if (queries.hasUserId()) {
      sql.append(" AND user_id = ?::uuid");
      params.add(queries.userIdAsUuid());
    }

    if (queries.hasExternalUserId()) {
      sql.append(" AND external_user_id = ?");
      params.add(queries.externalUserId());
    }

    if (queries.hasUserName()) {
      sql.append(" AND user_name LIKE ?");
      params.add("%" + queries.userName() + "%");
    }

    if (queries.hasEventType()) {
      List<String> eventTypes = queries.eventTypes();
      if (!eventTypes.isEmpty()) {
        if (eventTypes.size() == 1) {
          sql.append(" AND type = ?");
          params.add(eventTypes.get(0));
        } else {
          sql.append(" AND type IN (");
          sql.append(String.join(",", Collections.nCopies(eventTypes.size(), "?")));
          sql.append(")");
          params.addAll(eventTypes);
        }
      }
    }

    if (queries.hasIpAddress()) {
      sql.append(" AND ip_address = ?::inet");
      params.add(queries.ipAddress());
    }

    if (queries.hasUserAgent()) {
      sql.append(" AND user_agent LIKE ?");
      params.add("%" + queries.userAgent() + "%");
    }

    if (queries.hasDetails()) {
      for (Map.Entry<String, String> entry : queries.details().entrySet()) {
        String key = entry.getKey();
        String value = entry.getValue();
        // Use @> so the GIN index on detail can be used. Dotted keys (e.g.
        // `user.sub`) are expanded into a nested JSON object so containment
        // matches values stored at the corresponding path.
        sql.append(" AND detail @> ?::jsonb");
        params.add(JsonNestingBuilder.buildNestedObjectJson(key, value));
      }
    }

    if (queries.hasLooseDetails()) {
      for (Map.Entry<String, String> entry : queries.looseDetails().entrySet()) {
        String key = entry.getKey();
        String value = entry.getValue();
        // Opt-in (details_any.*) type-flexible match: string leaf OR, when the
        // value parses as a JSON scalar, the typed leaf. Both sides use @> so the
        // GIN index still applies (BitmapOr of the two index scans).
        String stringJson = JsonNestingBuilder.buildNestedObjectJson(key, value);
        Optional<String> typedJson = JsonNestingBuilder.buildTypedNestedObjectJson(key, value);
        if (typedJson.isPresent()) {
          sql.append(" AND (detail @> ?::jsonb OR detail @> ?::jsonb)");
          params.add(stringJson);
          params.add(typedJson.get());
        } else {
          sql.append(" AND detail @> ?::jsonb");
          params.add(stringJson);
        }
      }
    }

    sql.append(" ORDER BY created_at DESC, id DESC");
    sql.append(" LIMIT ?");
    sql.append(" OFFSET ?");
    params.add(queries.limit());
    params.add(queries.offset());

    return sqlExecutor.selectList(sql.toString(), params);
  }

  @Override
  public Map<String, String> selectOne(Tenant tenant, SecurityEventIdentifier identifier) {
    SqlExecutor sqlExecutor = new SqlExecutor();
    String sqlTemplate = selectSql + " WHERE tenant_id = ?::uuid AND id = ?::uuid";
    List<Object> params = new ArrayList<>();
    params.add(tenant.identifierUUID());
    params.add(identifier.valueAsUuid());

    return sqlExecutor.selectOne(sqlTemplate, params);
  }

  String selectSql =
      """
            SELECT
            id,
            type,
            description,
            tenant_id,
            tenant_name,
            client_id,
            client_name,
            user_id,
            user_name,
            external_user_id,
            ip_address,
            user_agent,
            detail,
            created_at
            FROM
            security_event
            """;
}
