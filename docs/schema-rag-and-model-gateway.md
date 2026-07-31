# Schema 导入、授权 RAG 与模型网关

## 1. 当前能力边界

HDB-021 和 HDB-031 建立以下受控链路：

```text
DATA_ADMIN -> Server SchemaSynchronizationService
           -> HMAC /internal/v1/schema/inspect
           -> Query Proxy DatabaseMetaData
           -> PostgreSQL 指纹/语义映射

用户问题 -> 已授权 SemanticCatalog
         -> 已授权物理 Schema Chunk
         -> 精确/词项/向量召回与确定性重排
         -> Spring AI ChatModel + OpenAI JSON Schema
         -> Query IR DTO
         -> HDB-030 确定性校验
```

当前公开的 `POST /api/v1/query-ir/generate` 只返回经过 HDB-030 校验的 Query IR 结果，
不编译、不执行 SQL，也不调用 Query Proxy 的查询执行端点。自然语言到执行结果的完整状态机、
SSE 和取消传播属于 HDB-050。

## 2. Schema 导入

Query Proxy 是唯一拥有 MySQL Driver 和分析库只读凭据的进程。Server 使用与查询执行相同的
服务身份、时间窗和 HMAC 签名调用 `POST /internal/v1/schema/inspect`。Proxy 在反序列化前完成
签名检查，只读取 `QUERY_PROXY_ALLOWED_TABLES` 内表的 `DatabaseMetaData`：

- 表/视图名称、类型和注释；
- 列名、JDBC 类型、物理类型、顺序、精度、可空性和注释；
- 索引名称、唯一性和有序列集合；
- 每个表、列、索引和完整快照的 SHA-256 指纹。

Server 的 `V6__create_authorized_schema_retrieval.sql` 保存当前快照和已经映射到发布语义模型的
物理资产。同步以 `(data_source_id, semantic_model_version)` 隔离：

- 快照指纹相同返回 `UNCHANGED`，不更新资产；
- 指纹变化时只更新 `asset_fingerprint` 变化的资产；
- 已删除或失去语义映射的表列同步删除；
- 无法映射到 `semantic_datasets`/`semantic_fields` 的物理对象不建立检索 Chunk；
- 源注释始终在清理控制字符并限制为 512 字符后持久化，用于治理和变更追踪；
- 索引摘要限制为 2048 字符，表级 Chunk 仍受统一字符上限约束；
- `SCHEMA_RAG_INCLUDE_COMMENTS=false` 时源注释不会进入 Chunk/Embedding，默认即为 `false`。

以 `DATA_ADMIN` 登录后触发同步：

```http
POST /api/v1/schema/synchronize?version=retail-sales-v1
Authorization: Bearer <access-token>
```

响应包含快照指纹、表列数量、语义模型版本和 `UPDATED`/`UNCHANGED` 状态。接口不会返回表注释、
列注释或其他 Schema 内容。

## 3. 先授权后检索

`AuthorizedSchemaRetriever` 首先调用 `SemanticCatalogService.loadAuthorizedCatalog`。该服务已经
按 Subject 的组织属性、密级和 PDP 决策过滤指标、维度、数据集和字段。物理 Chunk 查询再使用
这组允许的 `dataset_id`/`field_id` 作为 SQL 绑定参数，因此未授权资产在召回和打分前即被排除。

候选由已授权指标/维度/术语和与其映射的表/列/索引摘要组成。召回采用精确资产 ID、语义词项、
token overlap 和本地确定性 hash embedding 余弦相似度，之后按分数和稳定资产 ID 重排。每个
结果携带 `EXACT_ASSET_ID`、`SEMANTIC_TERM`、`TOKEN_OVERLAP`、`VECTOR_SIMILARITY` 等原因。
`retrieval_version` 绑定语义版本、策略版本、Schema 指纹和 embedding 版本，可用于重放和审计。
进入 Prompt 的候选数、字段范围和单 Chunk 长度均受服务端配置限制。

本地 hash embedding 不包含授权逻辑，也不向外部服务发送 Schema。后续替换企业向量库时必须
保持 `AuthorizedSchemaRetriever` 端口和“先授权、后检索”顺序不变，并实现删除同步和租户隔离。

## 4. Spring AI 模型网关

`ModelGateway` 是领域端口，位于 `integration/model` 的 `OpenAiCompatibleModelGateway` 使用
Spring AI 2.0 `ChatModel` 适配 OpenAI 兼容服务。Provider URL、API Key、模型和 Prompt 版本只
读取服务端受控配置，客户端请求不能覆盖这些值。每次调用设置：

- `temperature=0`、输出 token 上限、调用超时和有限重试；
- 公平 Semaphore 并发上限和获取超时；
- OpenAI `JSON_SCHEMA` response format，Schema 来自版本化 `query-ir.v1.schema.json`；
- 最小 Prompt：问题、query ID、语义/策略/召回版本和授权 Chunk；
- 模型响应严格反序列化为 `QueryIr`，检查 Bean Validation、query ID 和语义版本绑定；
- 候选无条件进入 HDB-030 `QueryIrValidator`，模型输出从不作为批准结果直接执行。

完整 messages、原始 payload、API Key 和自然语言问题不会写入普通日志或审计库。审计仅记录问题
SHA-256、Provider/模型/Prompt 版本、召回版本、Chunk 数、token 用量和结果状态。

## 5. 配置

真实值只写入被 Git 忽略的 `.env.server.local` 和 `.env.compose.local`：

```dotenv
LLM_BASE_URL=https://model-gateway.example.invalid/v1
LLM_API_KEY=<secret-reference>
LLM_MODEL=<controlled-model-name>
LLM_STRUCTURED_OUTPUT_MODE=JSON_SCHEMA
LLM_PROMPT_VERSION=query-ir-v1
LLM_MAXIMUM_CONCURRENT_REQUESTS=8
LLM_CONCURRENCY_ACQUIRE_TIMEOUT=2s
LLM_MAXIMUM_OUTPUT_TOKENS=4096
LLM_MAXIMUM_RETRIES=1

SCHEMA_RAG_MAXIMUM_CHUNKS=12
SCHEMA_RAG_CANDIDATE_LIMIT=64
SCHEMA_RAG_MAXIMUM_CHUNK_CHARACTERS=1200
SCHEMA_RAG_EMBEDDING_DIMENSIONS=128
SCHEMA_RAG_EMBEDDING_VERSION=local-hash-v1
SCHEMA_RAG_INCLUDE_COMMENTS=false
```

`LLM_BASE_URL` 应填写兼容服务实际接受的 API 前缀；常见服务要求以 `/v1` 结尾。不要把 Key 放入
浏览器变量、命令历史、普通日志、测试夹具或版本控制文件。

`LLM_STRUCTURED_OUTPUT_MODE` 默认且优先使用 `JSON_SCHEMA`，由 Provider 强制完整 Query IR
Schema。仅当兼容服务明确无法处理完整 Schema、但支持 OpenAI `json_object` 时，才可显式设为
`JSON_OBJECT`。兼容模式会把同一份版本化 Schema 放入系统消息；响应仍须依次通过严格 Jackson
反序列化、Bean Validation、请求版本绑定和 HDB-030 确定性校验，任何失败都不会进入 SQL 编译
或 Query Proxy。禁止配置为自由文本模式。

授权 RAG 的每个 Metric、Dimension 和物理 Schema Chunk 都显式携带来自授权语义目录的
`domain_id`。模型只能引用 `authorized_assets` 中的结构化域、数据集、字段和资产 ID，不允许从
展示文本猜测域，也不允许服务端在模型遗漏时静默补默认域。

## 6. 生成 IR

Schema 同步后，使用普通已授权用户令牌调用：

```http
POST /api/v1/query-ir/generate
Authorization: Bearer <access-token>
Content-Type: application/json

{
  "contract_version": "1.0",
  "query_id": "query-demo-001",
  "semantic_model_version": "retail-sales-v1",
  "question": "按月查看今年各区域销售额"
}
```

响应状态位于 `validation.status`：

- `VALID`：含标准化 IR 和 `ir_hash`，仍未执行；
- `CLARIFICATION_REQUIRED`：缺少时间范围、含义歧义或无可用 Schema 上下文；
- `REJECTED`：模型候选引用越权/未知资产或未通过确定性校验；
- HTTP `502 MODEL_ERROR`：模型超时、服务错误、无效 JSON 或响应绑定失败。

模型超时、无效 JSON、空响应或版本错配均不会触发 SQL 编译和 Query Proxy。空召回直接返回
`SCHEMA_CONTEXT_UNAVAILABLE` 澄清，不调用模型。

## 7. 验证与 Review

```powershell
./scripts/mvnw.ps1 -q test
./scripts/verify.ps1
./scripts/dependency-audit.ps1
```

Review 必须检查：Proxy allowlist、HMAC 时间窗、指纹删除传播、语义映射、PDP 过滤顺序、Chunk
上限、注释默认关闭、Prompt 中无未授权资产、JSON Schema fail-closed、模型配置不可由请求覆盖、
审计无原文/Secret，以及模型异常不存在 Query Proxy 执行分支。
