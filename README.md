# 电商销售报表智能体

四人课程项目，选题为《智能体应用实践》作业十二「智能报表生成助手」。运营人员上传一份虚构订单表，在同一个任务中生成、核对和修改销售报表。**模型决定要算什么，Java 负责计算、填入数字和独立核验。** 每个业务数字都要能追溯到订单快照、字段、期间和筛选条件。

> **当前进度**　已实现会话创建与历史查询、CSV 预览与确认、快照保存、月度指标与来源查询。可以通过 HTTP 验数。发送对话消息仍返回 501，HTML 发布、独立核验、真实模型对话和工作台尚待实现。
>
> **下一步做任务 10**　先按[CSV 月度预览](#csv-月度预览)复现任务 06。让摘要、表格和图表共用同一份指标索引，独立复算通过后再发布 HTML。

[快速启动](#快速启动)　[CSV 月度预览](#csv-月度预览)　[业务示例](#业务示例)　[处理链路](#处理链路)　[指标口径](#指标口径)　[代码与接口](#代码与接口)　[数据库](#数据库)　[测试与验收](#测试与验收)　[开发交接](#开发交接)

## 快速启动

在 `sales-report-agent` 目录执行命令。准备 JDK 21 和已运行的 Docker Desktop，使用项目自带的 Maven Wrapper。当前启动和测试无需模型密钥。

| 场景 | PowerShell 命令 | 后续操作 |
| --- | --- | --- |
| 在 IDEA 开发 | `.\start.ps1 -DatabaseOnly` | 用 IDEA 打开 [pom.xml](pom.xml)，项目 SDK 和 Maven 选 JDK 21，工作目录为项目根目录。运行 [SalesReportAgentApplication](src/main/java/org/example/salesreportagent/SalesReportAgentApplication.java)，或执行 `.\mvnw.cmd spring-boot:run`。 |
| 启动应用和 MySQL | `.\start.ps1` | 先停掉 IDEA 中的应用。脚本在本机打包，再由 Compose 构建和启动容器，等待健康检查通过。 |
| 从容器切回 IDEA | `docker compose stop app` | 保留 MySQL，避免两个应用争用 8080。 |
| 查看状态或停止 | `docker compose ps`、`docker compose stop` | 停止服务会保留数据卷。排错可用 `docker compose logs --tail 60 app`。 |

首次运行 [start.ps1](start.ps1) 会创建本地 `.env` 并生成三个随机密码，后续运行沿用已有配置。其他系统可复制 [.env.example](.env.example) 为 `.env`，填入三个不同的随机十六进制密码，再执行 `sh mvnw package && docker compose up -d --build --wait`。[Dockerfile](Dockerfile) 需要宿主机先生成 `target/sales-report-agent.jar`。

应用启动后，在默认端口检查以下两个地址。若在 `.env` 中改过 `APP_PORT`，请使用实际端口。

- [应用健康检查](http://localhost:8080/actuator/health) 正常时返回 `{"status":"UP"}`，包含默认数据源健康检查。订单只读账号另由数据库集成测试验证。
- [示例接口](http://localhost:8080/api/hello) 返回 `{"message":"hello world"}`。会话接口 `GET /api/sessions` 需要 MySQL；`POST /api/sessions/{id}/messages` 目前明确返回 501，详见下方接口实现状态。

## CSV 月度预览

应用启动后，在项目根目录用 PowerShell 7 执行以下示例。它会新建一个任务、导入虚构样本、确认映射并分别查询全渠道和 APP。端口改过时请调整第一行。

```powershell
$base = 'http://127.0.0.1:8080/api/sessions'
$sid = Invoke-RestMethod -Method Post -Uri $base -ContentType 'application/json' -Body '{"title":"CSV Demo"}'
$task = "$base/$sid"
$preview = Invoke-RestMethod -Method Post -Uri "$task/datasets" -Form @{file=Get-Item './docker/mysql/orders.csv'}
$preview | Format-List
if ($preview.issues.Count) { throw '请检查映射后再确认' }

$datasetId = Invoke-RestMethod -Method Post -Uri "$task/datasets/$($preview.uploadId)/confirm" -ContentType 'application/json' -Body '{}'
$all = Invoke-RestMethod -Uri "$task/metrics/monthly?month=2026-11"
$app = Invoke-RestMethod -Uri "$task/metrics/monthly?month=2026-11&channel=APP"
$all.cells.sales.value
$app.cells.mom
$app.cells.'previous.sales'.source
```

- **先预览。** `file` 是 multipart 文件字段。`suggestedMapping` 给出标准字段与原始列名的对应关系，`blankDimensions` 统计各维度空值笔数。出现歧义或缺列时，`issues` 会说明原因，完整行校验留到映射确认时。预览只在当前进程缓存，最长 15 分钟，总容量约 32 MiB，过期或重启需重传。
- **再确认。** `{}` 表示采用建议映射。若有两个金额列，可改传 `{"amount":"订单金额"}`。确认成功返回数据集 ID。同一上传和相同映射重试会返回原 ID。每个会话只能绑定一份快照，换文件需新建任务。
- **查询指标。** `month` 必填，可同时按 `channel`、`region`、`category` 筛选。响应中的 `cells` 是数字索引，包含 `sales`、`orders`、`avgOrder`、`refundRate`、`mom`、`yoy`、`daily.日期` 和 `category.品类名.share` 等。百分数值 26.90 表示 26.90%。每项的 `source` 记录取数条件，`inputKeys` 指向本响应中的原值。
- **检查覆盖。** `missingDays` 列出筛选前本月缺少的日期。本月缺日时可以查看已有金额，增长率暂不计算。如果已确认本期与比较期缺日均代表无订单，可加 `coverageConfirmed=true`。该参数仅对单次预览有效，不能凭空补出缺失的整月。不可比值返回 `null`，原因见 `source.rule`。

样本应返回 4,216 行、全渠道金额 1,486,980.00 元及 APP 环比 26.90%。这条路径供数据核对，尚未独立复算和发布，不写入 `report`。

## 业务示例

以下是**目标交互和验收预期**。一份任务绑定一份已确认快照，用户换文件时新建任务。界面规划为左侧任务列表、中间对话与快捷表单、右侧报表预览和历史版本。

| 用户操作 | 预期行为 | 版本 |
| --- | --- | --- |
| 上传样本，说“做一份十一月月报” | 样本同时包含 2025 年和 2026 年的十一月，先让用户选年份。 | 暂不生成 |
| 选择“2026 年 11 月，按品类看” | 有效成交额 1,486,980.00 元，展示文字摘要、指标表、日趋势、品类占比和来源。 | v1 |
| “只看 APP，其他不变” | 本期、上月和去年同期都限定 APP，成交额变为 822,827.00 元。 | v2 |
| “日趋势换成柱状图” | 保留时间、渠道和数值，只改图形，重新核验产物。 | v3 |
| “这个环比怎么算的？” | 本地来源卡展示两期原值、筛选和算式。 | 仍为 v3 |
| “成交额直接写成 300 万” | 拒绝手改金额，提示核对数据或更换筛选。 | 仍为 v3 |

**最值得抽查的是 v2 的环比。** 本期 822,827.00 元，上月 648,412.00 元，增长率为 `(822827 − 648412) ÷ 648412 ≈ 26.90%`。如果分母仍取全渠道上月值，即使两个数在原表里都能找到，也必须判错。

## 处理链路

先读 [ReportService.java](src/main/java/org/example/salesreportagent/service/ReportService.java) 的 `fromForm`、`fromChat` 和 `generate`，再读 [ReportServiceTests.java](src/test/java/org/example/salesreportagent/service/ReportServiceTests.java)。下图中，调用顺序与分支已写入编排类，CSV 导入、快照持久化和月度计算已能独立调用。规划、渲染、独立核验与报表发布尚未接通。

```mermaid
flowchart TD
    A["导入订单并确认映射"] --> B["冻结快照，加载本任务的方案与引用"]
    B --> C["表单提交"]
    B --> D["脱敏指令交给 ReportPlanner"]
    D --> E{"规划结果"}
    E -->|澄清或拒绝| F["返回问题或原因，不生成版本"]
    E -->|Ready| G["ReportSpec"]
    C -->|模型可用| G
    C -->|模型不可用| H
    E -->|模型不可用| H{"本轮条件已确认？"}
    H -->|否| F
    H -->|是，仅纯表| G
    G --> I["SpecValidator 校验方案"]
    I -->|合法| J["MetricService 计算并登记 ReportCell"]
    J -->|有数据| K["ReportRenderer 生成 HTML 或降级纯表"]
    K --> L["ReportVerifier 核对成品，再独立复算"]
    L -->|核验通过| M{"交付方式"}
    M -->|正常报表| N["追加版本，开放预览与下载"]
    M -->|降级纯表| O["只返回数据表，不新增正常版本"]
    I -->|非法方案| P["拦截，不覆盖旧版"]
    J -->|无数据| P
    L -->|核验失败| P
```

### 模型能看到什么

- **本地处理**　[ReportContext](src/main/java/org/example/salesreportagent/domain/ReportContext.java) 持有快照、编辑基准和引用映射。例如 `P` 代表用户选定的月份，`C` 代表 APP 渠道。真实取值、文件路径、订单明细、统计值、报告正文和完整聊天历史都留在本地。
- **模型输入**　[ReportPlanner.Input](src/main/java/org/example/salesreportagent/agent/ReportPlanner.java) 只接收去掉具体取值的指令、上版方案和允许引用。调用方需在进入 `fromChat` 前生成 `sanitizedIntent`，目前尚未实现脱敏。
- **工具权限**　[ReportTools](src/main/java/org/example/salesreportagent/agent/ReportTools.java) 约定 `inspectSchema` 查标准字段、`lookupMetric` 查口径、`submitPlan` 提交方案并返回状态。工具由服务端绑定当前任务。真实 Spring AI 调用和每轮最多 5 次工具、最多 1 次纠正的限制仍待实现。
- **模型输出**　[ReportSpec](src/main/java/org/example/salesreportagent/domain/ReportSpec.java) 只描述受支持的模板、指标、维度、章节和图形。禁止模型给出业绩值、SQL、自由公式或脚本。接入时还要拒绝未知属性、越权引用和用户未确认的变更。

下面用 Java 枚举名表示 v2 的候选方案。这是结构示例，不能直接向当前服务发送。

```json
{
  "template": "MONTHLY",
  "periodRef": "P",
  "filters": { "CHANNEL": "C" },
  "metrics": ["VALID_SALES", "ORDER_COUNT", "AVG_ORDER", "REFUND_ORDER_RATE", "MOM", "YOY", "SHARE"],
  "groupBy": "CATEGORY",
  "sections": ["SUMMARY", "METRICS", "TREND", "BREAKDOWN", "SOURCES"],
  "chart": "LINE",
  "topN": null
}
```

### 如何阻止错误报告发布

| 检查点 | 必须检查的内容 | 失败行为 |
| --- | --- | --- |
| `SpecValidator.isValid` | 指标与字段白名单、引用归属、排名上限、相对上版的变更 | `INVALID_PLAN`，不进入计算 |
| `ReportVerifier.matchesOutput` | 按位置对照正文、表格和图表，查漏项、错绑、未登记数字及单位 | `INVALID_OUTPUT`，不发布 |
| `ReportVerifier.matchesSnapshot` | 重新读取快照，用独立的筛选和聚合逻辑复算，不复用生产计算结果 | `SOURCE_MISMATCH`，不发布 |

`MetricService` 返回空结果时，编排层返回 `NO_DATA`。模型不可用时，只有**本轮已确认**的条件可以用于降级，条件不足返回 `NeedsInput("form")`。降级表也要核验，不含叙述或图表。核验器异常应停止交付，后续 HTTP 实现需明确返回失败，不能把它当成模型超时。

## 指标口径

本项目使用 `sales-v1`。样本为虚构的单店人民币订单，**一行一单，按下单日归期，取快照最终状态**。固定输入为 [docker/mysql/orders.csv](docker/mysql/orders.csv)，含 4,216 条记录，覆盖 2025 年 11 月、2026 年 9 至 11 月，中间月份没有数据。

| 字段 | 导入约定 |
| --- | --- |
| `order_id`、`order_date` | 必填。订单号按文本处理，保留前导零，全表唯一。日期按上海时间归日。 |
| `amount`、`status` | 必填。金额非负、单位元、最多两位小数。状态限 `paid`、`shipped`、`refunded`、`cancelled`。当前只处理全额退款。 |
| `region`、`category`、`channel` | 可选维度。缺列禁用对应操作，空值归到“未标注”并提示。 |

单文件不超过 10 MB、每份快照最多 10,000 行。支持 UTF-8、BOM、引号内逗号及换行。逻辑记录号从 1 开始，包含表头。空文件、重复表头、坏行、重复单号、无效金额与未知状态不能写入快照。未识别的列默认不入快照。多个候选金额列需要用户选择。

| 指标 | 计算与展示规则 |
| --- | --- |
| 有效成交额、成交单数、平均每单金额 | 只计 `paid` 和 `shipped`。金额求和、订单号去重计数，均单金额为两者相除。全退单已排除，不再扣减。 |
| 退款订单率 | `refunded` 单数除以 `paid + shipped + refunded` 的单数。排除取消单。 |
| 环比、同比 | `(本期 − 基期) ÷ 基期`。自然月分别对上月和去年同月。周一至周日分别对前一周和上一 ISO 周历年同周号。 |
| 占比与排名 | 分母为相同筛选下的全部有效成交额，含未上榜组。按金额降序，同额按名称码点升序。默认前 3 名，可选 1 至 10 名。 |
| 显著波动 | 环比绝对值达到 20% 即标记，按未舍入值判断。仅描述观测到的变化，不推断原因。 |

Java 使用 `BigDecimal`，MySQL 金额用 `DECIMAL(18,2)`。在展示时按 `HALF_UP` 将金额和百分数保留两位。筛选前先检查日期覆盖。缺日且未确认完整时暂停发布。缺基期或分母为零时显示“—”，不写增长结论。本期筛选无记录时提示改选，有记录但全部取消或全退时，成交额和成交单数为零。

## 代码与接口

源码位于 [org.example.salesreportagent](src/main/java/org/example/salesreportagent)。使用 Java 21、Spring Boot 4.1.3、Spring AI 2.0.2、MyBatis-Plus 3.5.16、Lombok、MySQL 8.0。依赖版本见 [pom.xml](pom.xml)，运行设置见 [application.yaml](src/main/resources/application.yaml)。

> **代码风格约定**　课程项目优先简单可读：控制器、服务、持久化各自成层；单表增删改查用 MyBatis-Plus 的 `entity` + `mapper`（`BaseMapper`），SQL 不写进 Service；实体用 Lombok `@Data`，不再手写 getter/setter；控制器和服务直接写具体类，不做接口 + 实现分离；接口返回的数据对象用 `record`；`ReportService` 尚未实现的协作者暂时保留接口。IDEA 需启用 Lombok 插件（新版已内置）。

| 位置 | 已有内容 | 接下来要做的事 |
| --- | --- | --- |
| `controller` | [SessionController](src/main/java/org/example/salesreportagent/controller/SessionController.java) 管理会话，[DatasetController](src/main/java/org/example/salesreportagent/controller/DatasetController.java) 负责上传、确认和月度预览。 | 补齐对话发送、报表生成与下载。 |
| `common` | `ApiError` 与 `GlobalExceptionHandler` 统一返回状态码和用户可读的消息。 | 按需补充校验类异常。 |
| `domain` | [DatasetSnapshot](src/main/java/org/example/salesreportagent/domain/DatasetSnapshot.java)、[ReportSession](src/main/java/org/example/salesreportagent/domain/ReportSession.java)、`ReportSpec`、`ReportContext`、[ReportCell](src/main/java/org/example/salesreportagent/domain/ReportCell.java) 已定义。 | 保持模型方案、本地实值和计算结果的边界。用 `inputKeys` 关联比例的原值。 |
| `service` | `SessionService` 负责会话。[DatasetService](src/main/java/org/example/salesreportagent/service/DatasetService.java) 调用 [CsvOrderParser](src/main/java/org/example/salesreportagent/service/CsvOrderParser.java) 校验文件。[MetricService](src/main/java/org/example/salesreportagent/service/MetricService.java) 按快照生成指标索引。 | 实现 [SpecValidator](src/main/java/org/example/salesreportagent/service/SpecValidator.java)、[ReportRenderer](src/main/java/org/example/salesreportagent/service/ReportRenderer.java)、[ReportVerifier](src/main/java/org/example/salesreportagent/service/ReportVerifier.java)，再组装 `ReportService`。 |
| `agent`、`config` | [SchemaTool](src/main/java/org/example/salesreportagent/agent/SchemaTool.java) 可通过 Spring AI 本地回调查询标准字段。 | 接入真实模型，限制工具权限和预算，验证外发请求。 |
| `entity` | `SessionEntity`、`ChatMessageEntity`、[DatasetEntity](src/main/java/org/example/salesreportagent/entity/DatasetEntity.java) 分别对应任务、消息和快照。 | 后续增加 `report` 实体。 |
| `mapper` | `SessionMapper`、`ChatMessageMapper`、[DatasetMapper](src/main/java/org/example/salesreportagent/mapper/DatasetMapper.java) 使用 MyBatis-Plus 的 `BaseMapper`。 | 复杂 SQL 放在 Mapper XML，业务层不拼接 SQL。 |
| `repository` | [OrderSnapshotStore](src/main/java/org/example/salesreportagent/repository/OrderSnapshotStore.java) 将标准订单及逻辑记录号写入 JSON 快照，读取时核对任务目录和文件摘要。 | `ReportRepository` 待实现版本存取和发布事务。 |

### HTTP 接口状态

除第一行外，以下均为 `/api/sessions` 下的相对路径。缺少参数或文件类型错误返回 400，找不到任务、上传记录或快照记录返回 404，已有快照冲突或快照损坏返回 409，超限返回 413，字段、记录或筛选不合法返回 422。

| 方法和路径 | 意图 |
| --- | --- |
| `POST /api/sessions`、`GET /api/sessions` | 创建任务、列出任务 |
| `GET /{sessionId}/messages`、`POST /{sessionId}/messages` | GET 可读历史。POST 暂时返回 501。 |
| `POST /{sessionId}/datasets` | 上传 CSV，返回映射候选和问题 |
| `POST /{sessionId}/datasets/{uploadId}/confirm` | 确认映射并冻结快照 |
| `GET /{sessionId}/metrics/monthly` | 读取已确认快照，返回月度指标、日趋势、品类占比和来源。 |
| `POST /{sessionId}/reports` | 待实现。从已确认表单生成报告 |
| `GET /{sessionId}/reports/{version}/cells/{key}` | 待实现。核对某一版本的指定数字 |
| `GET /{sessionId}/reports/{version}/artifact` | 待实现。获取该版本已核验的 HTML |

## 数据库

库名 `sales_report`，宿主机默认连接 `127.0.0.1:3307`，Compose 内连接 `mysql:3306`。端口冲突时修改本地 `.env` 的 `DB_PORT` 或 `APP_PORT`。只在本机查看密码，不把 `.env`、凭据、运行日志或用户上传内容交给其他模型。

| IDEA 数据源账号 | 密码配置项 | 能看到什么 |
| --- | --- | --- |
| `report_app` | `DB_APP_PASSWORD` | 下列 4 张业务表，共 28 个字段。可以更新会话，其余三表只读和追加。 |
| `report_reader` | `DB_READER_PASSWORD` | 只能读取 Views 下的 `v_sales_order`，不能读取订单底表或会话数据。 |

[建表 SQL](docker/mysql/init/01-schema.sql) 定义数据结构。[演示库脚本](docker/mysql/init/02-demo.sql) 另建一张 `demo_order` 和一个视图，管理员可见 5 张表和 1 个视图。默认 JDBC 数据源使用 `report_app`，`report.source` 预留给只读连接。

| 表 | 字段 | 关键约束 |
| --- | --- | --- |
| `report_session` | id、title、created_at、updated_at | 一次任务一行。写入消息或报表时需由业务逻辑更新会话时间。 |
| `chat_message` | id、session_id、role、content、tool_call_json、created_at | 按会话过滤、按 id 正序读。工具调用只存脱敏摘要。 |
| `dataset` | id、session_id、source_type、source_name、file_path、schema_json、row_count、created_at | 一个会话最多一个已确认快照，换文件新建任务。 |
| `report` | id、session_id、dataset_id、version、template_type、plan_json、result_json、verify_status、file_path、created_at | 同会话版本号唯一，快照必须属于该会话。只允许写入 `verify_status = 1`。 |

**多轮修改的依据是选中版本的方案。** `plan_json` 需保存完整方案与本地解析后的条件，`result_json` 保存计算值和来源。重新规划时只发送替换成引用后的方案。查看历史不改变编辑基准。成功修改追加新版本，同一会话按 `ORDER BY version DESC LIMIT 1` 读最新版。数据库只检查核验标志，真实复算必须在发布前完成。

**精简后的设计取舍。** `report` 没有单列父版本号，来源明细放在 JSON 中。待答状态和请求去重也没有专用列。`baseVersion` 和 `requestId` 已出现在请求契约中，恢复待答状态、防止重复提交和并发覆盖仍需在会话逻辑中实现。保存历史版本时，要能重建当时使用的引用与实际条件。

**存储注意事项。** [初始化脚本](docker/mysql/init) 仅在空数据卷上运行。修改 SQL 或 `.env` 不会自动更新已有库表和账号密码。IDEA 默认使用 `./data`，容器使用 `report-data` 卷，二者默认不共享快照和报表文件。切换运行方式后若文件找不到，先核对 `REPORT_STORAGE` 和文件相对路径。

## 测试与验收

### 现有测试能证明什么

| 运行方式 | 覆盖范围 |
| --- | --- |
| `.\mvnw.cmd "-Dtest=ReportServiceTests" test` | 5 项编排测试。使用 Mockito 替身检查调用顺序、澄清、拒绝、核验失败和纯表降级，无需真实模型。 |
| `.\mvnw.cmd "-Dtest=SessionControllerTests" test` | 5 项会话路由测试：创建、列表、消息历史、404 原因、对话发送 501、非法 JSON 400。不连数据库。 |
| `.\mvnw.cmd "-Dtest=CsvOrderParserTests,MonthlyMetricServiceTests,SchemaToolTests" test` | CSV 格式与边界、全渠道和 APP 指标、跨期比较、零分母、Spring AI 本地只读工具回调。 |
| `.\mvnw.cmd verify` | 默认运行无需数据库的测试并打包。 |
| 开启 `REPORT_DB_TEST=true` 后执行 `verify` | 另跑 11 项集成测试。[ReportDatabaseTests](src/test/java/org/example/salesreportagent/ReportDatabaseTests.java) 验证数据库约束和授权，[SessionServiceTests](src/test/java/org/example/salesreportagent/service/SessionServiceTests.java) 验证会话读写，[DatasetControllerTests](src/test/java/org/example/salesreportagent/controller/DatasetControllerTests.java) 通过 MockMvc 和 MySQL 验证导入、快照隔离、篡改拦截与查询。测试写入会回滚。 |

在项目默认演示库上跑完整测试时，先启动 MySQL。以下命令在结束后恢复当前 PowerShell 进程原有的测试开关。

```powershell
.\start.ps1 -DatabaseOnly
$previous = $env:REPORT_DB_TEST
try {
    $env:REPORT_DB_TEST = 'true'
    .\mvnw.cmd verify
} finally {
    $env:REPORT_DB_TEST = $previous
}
```

当前共 34 项工程测试，其中 11 项需要真实 MySQL。课程还需独立评测实际生成的文件、真实工具调用和耗时。按项目计划准备 32 条用例，其中 24 条开发期可见、8 条留验。记录版本、输入、预期、实际、失败原因和复测结果。

**任务 03 工具连通记录。** [SchemaToolTests](src/test/java/org/example/salesreportagent/agent/SchemaToolTests.java) 使用虚构的金额字段调用 `inspectSchema`，核对返回的字段名、类型与角色，并检查响应未包含快照路径、任务 ID 或数据集 ID。本次未配置模型服务，真实模型选择工具、发起调用和接收反馈的过程需在任务 14、15 补验。

### 独立核对样本

用 `report_reader` 执行下列只读 SQL。先查本期和两个基期，再对照 Java 的结果。三个期间使用相同的有效订单定义。

```sql
SELECT DATE_FORMAT(order_date, '%Y-%m') AS period_key,
       COUNT(*) AS valid_orders,
       SUM(amount) AS valid_sales,
       SUM(CASE WHEN channel = 'APP' THEN amount ELSE 0 END) AS app_sales
FROM v_sales_order
WHERE status IN ('paid', 'shipped')
  AND (order_date BETWEEN '2025-11-01' AND '2025-11-30'
       OR order_date BETWEEN '2026-10-01' AND '2026-11-30')
GROUP BY DATE_FORMAT(order_date, '%Y-%m')
ORDER BY period_key;
```

| 期间 | 全渠道成交单数 | 全渠道有效成交额（元） | APP 有效成交额（元） |
| --- | ---: | ---: | ---: |
| 2025-11 | 897 | 1,217,331.00 | 631,655.00 |
| 2026-10 | 951 | 1,182,046.00 | 648,412.00 |
| 2026-11 | 1,005 | 1,486,980.00 | 822,827.00 |

### 课程验收清单

以下为验收目标。九项 P0 涵盖三源接入与字段理解、指标计算与异常识别、文字与来源、三种模板、生成后核验和防编造。正常报告以文字为主，图表辅助。周报侧重前周对照和日趋势，月报侧重同比环比和品类占比，经营分析侧重分组排名与差额。目标为数字准确率 100%、无源外业务数字、单次生成不超过 60 秒。

| 场景 | 用什么判断通过 |
| --- | --- |
| T1 Excel 周报 | 等值转存样本，选 2026 年 11 月 9 至 15 日。七天齐全，有效成交额 394,866.00 元，环比 +31.98%。 |
| T2 抽查数字 | 从摘要、表格或图表数据点查回字段、快照、期间和分母。同额但错绑月份也要拦截。 |
| T3 源外数字 | 拒绝手填业绩和无成本依据的利润。测试中向成品插入陌生数字时禁止发布。 |
| T4 比较口径 | 全渠道 11 月环比 +25.80%、同比 +22.15%。去掉上年同期后仅同比不可比。 |
| T5 模型不可用 | 已确认条件只返回核验后的纯数据表。断开核验器则不返回新产物。 |
| T6 切换模板 | 保持月份和渠道，从月报切到经营分析，出现排名和差额，总额不变。 |

## 开发交接

### 下一次从哪里开始

**任务 06 已提供真实数据入口。** 先核对 `cells.sales`、`cells.mom.inputKeys` 和对应的两期来源。任务 10 接入受控 HTML 模板、核验和发布，任务 11 需分别验证改一分钱、同值错期与插入未登记数字都会被拦截。不能把月度预览直接当作核验通过的报表。

| 里程碑 | 任务号 | 可交付的成果 |
| --- | --- | --- |
| M1 统一需求与口径 | 01–04 | 对齐字段、样本和接口。研发主线已有工程骨架。 |
| M2 跑通 CSV 月报 | 05–11 | 从 06 的导入与计算开始，再做 10 的离线 HTML 与独立核验、11 的错误注入测试。固定方案只用于开发联调。 |
| M3 演示对话修改 | 12–15 | 接入会话与消息持久化、真实 Spring AI 工具调用和三栏工作台，复现 v1 至 v3。 |
| M4 完成课程功能 | 16–20 | 补齐 Excel、只读视图接入、周报、经营分析、异常检测和离线降级。 |
| M5 评测与回归 | 21–24 | 实测 32 条用例，核查数字准确率、口径一致率、完整交付率和最慢请求。 |
| M6 答辩与提交 | 25–28 | 新环境复现，核对源码、配置、初始化数据、PRD、设计、实测和四份个人说明，演示不超过 10 分钟。 |

### 给新成员和接手模型的阅读顺序

1. **先定位任务。** 读本文的现状与业务示例，确定本轮只改哪个环节、用什么结果验收。保持四人课程项目的规模，使用 Java 单体和一个 MySQL 实例，优先做好必验项。可配置模板、定时生成、Markdown、Word 和 PDF 导出按 P1 单列进度。
2. **沿着代码核实。** 从 `ReportService` 和对应测试进入，查看当前接口是否已有实现，再查建表 SQL。已有方案保留四张业务表。旧资料中的 `report_version`、`report_cell` 和 `runMetric` 返回聚合值给模型的做法不适用于当前工程。
3. **用证据更新进度。** 对新增行为补测试，记录实际执行的命令、结果和未验证部分。如果实现、接口或运行方式变化，同步修订本页。向其他模型提供本 README、相关接口与测试即可，不要附带 `.env` 或真实业务数据。

项目资料位于 [docs](docs/) 目录。课程作业原文由课程组另行提供。

- 作业十二和通用提交要求决定[验收范围](#课程验收清单)。
- [项目 PRD](docs/电商销售报表智能体-PRD.md) 约定交互、口径与边界。[28 项任务表](docs/电商报表-28项任务录入表.md) 和 [进度看板](docs/电商报表-28项任务进度看板.html) 用于分工。
- [开题阶段的主流程方案](docs/开题阶段/docs/03-对话式报表智能体-方案确认与处理链路.md) 说明规划、多轮修改和核验的设计缘由。[原型样报](docs/开题阶段/sample/report_sample.html) 用于参考版式，其样例程序的校验结果不能计入本工程评测。
