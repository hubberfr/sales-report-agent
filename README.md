# 电商销售报表智能体

四人课程项目，选题为《智能体应用实践》作业十二「智能报表生成助手」。运营人员上传一份虚构订单表，在同一个任务中生成、核对和修改销售报表。**模型决定要算什么，Java 负责计算、填入数字和独立核验。** 每个业务数字都要能追溯到订单快照、字段、期间和筛选条件。

> **当前进度**　已实现会话创建与历史查询、CSV 预览与确认、快照保存、月度指标与来源查询，以及表单月报的离线 HTML 生成、独立复算、成品核验和版本发布。发送对话消息仍返回 501，真实模型对话、前端工作台和纯表降级入口尚待实现。
>
> **下一步**　补充任务 11 的错误注入验收材料，再接入任务 12–15 的对话与工作台。
>
> **组员协作**　每天开工/收工流程、分支和 Gitee Pull Request 规范见 [团队协作与 Gitee 使用指南](docs/团队协作与Gitee使用指南.md)。

[快速启动](#快速启动)　[项目结构](#项目结构)　[CSV 月度预览](#csv-月度预览)　[生成与下载月报](#生成与下载月报)　[业务示例](#业务示例)　[处理链路](#处理链路)　[指标口径](#指标口径)　[代码与接口](#代码与接口)　[数据库](#数据库)　[测试与验收](#测试与验收)　[开发交接](#开发交接)　[团队协作与 Gitee](docs/团队协作与Gitee使用指南.md)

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

## 项目结构

项目是一个单模块 Maven/Spring Boot 应用。主代码按业务功能分包：每个功能目录放该功能的 Controller、Service 和请求/响应数据对象，需要持久化的功能把 Entity、Mapper 放进该功能的 `persistence` 子包。跨功能共享的数据对象集中在 `domain`，离线图表脚本放在 `src/main/resources`，本地运行的快照和报表文件不提交。

```text
sales-report-agent/
├─ pom.xml、mvnw、mvnw.cmd、.mvn/       # Maven 构建与 Wrapper
├─ start.ps1                             # 本地启动 MySQL / 应用
├─ compose.yaml、Dockerfile              # 容器构建与编排
├─ .env.example                          # 本地配置模板（复制为 .env 后使用）
├─ .github/、.gitee/                     # PR 模板
├─ docker/mysql/
│  ├─ init/                              # 建表、演示数据和只读账号脚本
│  └─ orders.csv                         # 固定虚构订单样本
├─ docs/                                 # PRD、任务/验收、协作指南与开题资料
├─ src/
│  ├─ main/
│  │  ├─ java/org/example/salesreportagent/
│  │  │  ├─ SalesReportAgentApplication.java
│  │  │  ├─ common/                      # 统一错误响应、示例接口、带摘要校验的文件存储
│  │  │  ├─ domain/                      # 共享 record：快照、报表方案/上下文/单元格、订单
│  │  │  ├─ session/                     # 任务与消息
│  │  │  │  └─ persistence/              # SessionEntity/ChatMessageEntity 及 Mapper
│  │  │  ├─ dataset/                     # CSV 上传、确认与快照
│  │  │  │  └─ persistence/              # DatasetEntity/DatasetMapper/OrderSnapshotStore
│  │  │  ├─ metric/                      # 月度指标计算与预览接口
│  │  │  ├─ report/                      # 报表准备、核验、HTML 渲染、归档和接口
│  │  │  │  ├─ model/                    # PreparedReport
│  │  │  │  ├─ persistence/              # ReportEntity、ReportMapper
│  │  │  │  ├─ render/                   # ReportRenderer、ReportText
│  │  │  │  └─ validation/               # SpecValidator、SnapshotVerifier、ReportOutputVerifier
│  │  │  ├─ agent/                       # SchemaTool，以及待接入的规划/工具接口
│  │  │  └─ config/                      # 配置包说明（预留）
│  │  └─ resources/
│  │     ├─ application.yaml             # 数据源、存储路径与 Spring 配置
│  │     └─ static/echarts.min.js        # 离线 HTML 内嵌的图表库
│  └─ test/
│     ├─ java/org/example/salesreportagent/
│     │  ├─ acceptance/                  # 订单样本验收
│     │  ├─ report/                      # 月报准备、渲染、核验、发布与接口测试
│     │  ├─ dataset/、metric/、session/  # 对应功能测试
│     │  ├─ common/、agent/              # 通用接口与 SchemaTool 测试
│     │  └─ *Tests.java                  # 应用上下文、数据库约束、用例目录守卫
│     └─ resources/acceptance/           # 边界 CSV、orders.xlsx、test-cases.csv
├─ target/                               # Maven 构建产物（不提交）
└─ data/                                 # 本地快照和报表 HTML（不提交）
```

结构说明：

- **按功能分包**：每个功能目录同时放该功能的 Controller、Service 和接口数据对象；只有表映射实体、Mapper 与本地文件存储放在 `persistence`。旧的按 `controller/service/entity/mapper` 全局分层已移除。
- **依赖方向**：`report` 通过公开的 Service 使用 `dataset` 和 `metric`，不直接访问它们的持久化实现；`domain` 只放跨功能共享的 record，不依赖 Spring 或 MyBatis；`agent` 的规划与工具接口不持有数据库访问权限。
- **测试位置**：测试包与主代码的功能分包对应；`acceptance` 放样本级验收，`src/test/resources/acceptance` 放样本和边界数据。数据库集成测试通过 `REPORT_DB_TEST=true` 开启。
- **运行产物**：开发配置默认把快照和报表写到 `./data`，容器部署使用数据卷；它们和 `.env` 都不提交到 Git。`target/` 是 Maven 构建输出。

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

样本应返回 4,216 行、全渠道金额 1,486,980.00 元及 APP 环比 26.90%。这个接口只用于数据预览，不写版本；要生成并发布离线 HTML 请使用下一节的报表接口。

## 生成与下载月报

确认数据集后，可以先用 `POST /{sessionId}/reports/prepare` 预览准备结果（不写版本、不生成文件），再用 `POST /{sessionId}/reports` 生成并发布离线 HTML。发布前依次经过方案校验、指标计算、重读快照独立复算和成品核验；任何一步失败都不会新增版本。

```powershell
$body = '{"month":"2026-11","channel":"APP","groupBy":"CATEGORY","chart":"LINE"}'
$ready = Invoke-RestMethod -Method Post -Uri "$task/reports/prepare" -ContentType 'application/json' -Body $body
$ready.cells.sales.value

$published = Invoke-RestMethod -Method Post -Uri "$task/reports" -ContentType 'application/json' -Body $body
$version = $published.version
Invoke-WebRequest -Uri "$task/reports/$version/artifact" -OutFile "report-$version.html"
Invoke-RestMethod -Uri "$task/reports" | Format-Table
Invoke-RestMethod -Uri "$task/reports/$version/cells/previous.sales"
```

- **请求参数**　`month` 必填（`yyyy-MM`）；`channel`、`region`、`category` 为筛选值；`groupBy` 可选 `CATEGORY`、`CHANNEL`、`REGION`，省略时在有品类列的快照上默认按品类分组；`chart` 可选 `LINE`、`BAR`、`NONE`，默认 `LINE`；`coverageConfirmed` 默认 `false`。未知字段（例如自行传入 `sales`）返回 400，不会进入计算。
- **同一份数字索引**　响应的 `cells` 以 `ReportCell` 保存数值、单位、`inputKeys` 和 `source`（数据集、字段、起止日期、筛选条件、规则、行数）。`summaryKeys` 列出摘要指标，`trend` 列出逐日 `salesKey`，`groups` 列出分组 `salesKey`/`shareKey`；摘要、指标表、图表数据和来源附录都从这同一份索引取值。
- **离线文件**　生成的是单文件 HTML：样式、ECharts 脚本和图表数据全部内嵌，不引用 CDN 或本地静态服务器，断网也能打开。`artifact` 默认内联显示，加 `?download=true` 可强制下载。仓储文件被篡改（摘要不符）时读取返回 409。
- **固定展示口径**　月报固定包含摘要、核心指标、日趋势、所选维度的分组和来源附录；摘要重点写成交额最高的组。分组占比的分母为相同筛选下的全部有效成交额；环比、同比按差额正负写“增长/下降/持平”，不可比时写“不可比”并显示“—”。本期缺日且未确认时为 422；确认缺日属于无订单后继续计算。
- **版本与审计**　每成功发布一次追加一个版本。`GET /{sessionId}/reports` 返回版本列表，`GET /{sessionId}/reports/{version}` 返回该版本的 `PreparedReport`，`GET /{sessionId}/reports/{version}/cells/{key}` 返回单个 `ReportCell` 的来源。旧版本保持不变；失败的重试不会覆盖上一版。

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

当前后端已能通过 `POST /reports` 生成与上表 v1–v3 对应的表单月报；自然语言对话、工作台和三栏预览尚未接入。

**最值得抽查的是 v2 的环比。** 本期 822,827.00 元，上月 648,412.00 元，增长率为 `(822827 − 648412) ÷ 648412 ≈ 26.90%`。如果分母仍取全渠道上月值，即使两个数在原表里都能找到，也必须判错。

## 处理链路

当前已接通的是**表单驱动的月报链路**。从 [ReportController.java](src/main/java/org/example/salesreportagent/report/ReportController.java) 的 `POST /reports` 进入 [ReportService.java](src/main/java/org/example/salesreportagent/report/ReportService.java)，再依次经过 [ReportPreparationService.java](src/main/java/org/example/salesreportagent/report/ReportPreparationService.java)、[MetricService.java](src/main/java/org/example/salesreportagent/metric/MetricService.java)、[SnapshotVerifier.java](src/main/java/org/example/salesreportagent/report/validation/SnapshotVerifier.java)、[ReportRenderer.java](src/main/java/org/example/salesreportagent/report/render/ReportRenderer.java)、[ReportOutputVerifier.java](src/main/java/org/example/salesreportagent/report/validation/ReportOutputVerifier.java) 和 [ReportArchiveService.java](src/main/java/org/example/salesreportagent/report/ReportArchiveService.java)。对应核心测试是 [ReportPreparationTests.java](src/test/java/org/example/salesreportagent/report/ReportPreparationTests.java)、[ReportRendererTests.java](src/test/java/org/example/salesreportagent/report/ReportRendererTests.java)、[ReportServiceTests.java](src/test/java/org/example/salesreportagent/report/ReportServiceTests.java) 和需要 MySQL 的 [ReportControllerTests.java](src/test/java/org/example/salesreportagent/report/ReportControllerTests.java)。

```mermaid
flowchart TD
    A["导入订单并确认映射"] --> B["冻结快照，加载本任务的数据"]
    B --> C["POST reports：月份、筛选、分组、图表"]
    C --> D["ReportPreparationService 组装 ReportSpec 与本地引用"]
    D --> E["SpecValidator 校验方案、引用和字段"]
    E -->|非法| X["422：不计算、不生成文件、不写版本"]
    E -->|合法| F["MetricService 计算并登记 ReportCell"]
    F -->|无记录或本期缺日未确认| X
    F --> G["SnapshotVerifier 重读快照，独立筛选与聚合"]
    G -->|不一致| X
    G --> H["ReportRenderer 生成内嵌 CSS/JS/ECharts 的单文件 HTML"]
    H --> I["ReportOutputVerifier 检查 data-cell 的值、单位、期间、图表数据和额外数字"]
    I -->|不一致| X
    I --> J["ReportArchiveService 保存 HTML 并写入 report 表"]
    J --> K["GET artifact 预览或下载；旧版本不变"]
```

`ReportPreparationService.prepare(context, spec)` 还保留了从 `ReportContext`/`ReportSpec` 进入的入口，供后续对话编排复用；当前 HTTP 表单只走 `monthly(...)`。`ReportRenderer.renderTable(...)` 已提供纯表 HTML，尚未接到“模型不可用”的降级分支；对话、规划工具和真实模型调用仍待实现。

### 模型能看到什么

- **本地处理**　[ReportContext](src/main/java/org/example/salesreportagent/domain/ReportContext.java) 持有快照、编辑基准和引用映射。例如 `P` 代表用户选定的月份，`C` 代表 APP 渠道。真实取值、文件路径、订单明细、统计值、报告正文和完整聊天历史都留在本地。
- **模型输入**　[ReportPlanner.Input](src/main/java/org/example/salesreportagent/agent/ReportPlanner.java) 只接收去掉具体取值的指令、上版方案和允许引用。未来接入对话编排时，由服务端先生成脱敏指令；目前尚未实现脱敏。
- **工具权限**　[ReportTools](src/main/java/org/example/salesreportagent/agent/ReportTools.java) 约定 `inspectSchema` 查标准字段、`lookupMetric` 查口径、`submitPlan` 提交方案并返回状态。工具由服务端绑定当前任务。真实 Spring AI 调用和每轮最多 5 次工具、最多 1 次纠正的限制仍待实现。
- **模型输出**　[ReportSpec](src/main/java/org/example/salesreportagent/domain/ReportSpec.java) 只描述受支持的模板、指标、维度、章节和图形。禁止模型给出业绩值、SQL、自由公式或脚本。接入时还要拒绝未知属性、越权引用和用户未确认的变更。

下面用 Java 枚举名表示 v2 的候选方案。这是 `ReportSpec` 的结构示例，不是本工程的表单请求体；表单月报请求见[生成与下载月报](#生成与下载月报)。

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

| 检查点 | 必须检查的内容 | 当前失败行为 |
| --- | --- | --- |
| `SpecValidator.isValid` | 当前只允许月报、完整自然月、已知字段与筛选引用、已实现的章节和图表；禁止 `SALES_DELTA`、`RANKING`、`CHANGES` 以及非空的 `topN`。 | 422，不进入计算。 |
| `SnapshotVerifier.matchesSnapshot` | 重读快照，用独立的筛选、分组和求和逻辑复算，逐项对照每个 `ReportCell` 的数值、单位、来源字段、起止日期、条件、行数和 `inputKeys`。 | 422，不进入 HTML 发布。 |
| `ReportOutputVerifier.verify` | 检查页面中每个 `data-cell` 的显示值、单位标记、期间标记，要求登记指标全部出现，再扫描标题、正文、表格里的数字，拒绝未登记数字；同时核对内嵌图表数据与登记值。 | 422，返回差异摘要，不写版本。 |
| `ReportArchiveService.publish` | 只在上述检查全部通过后被调用；写入 `verify_status = 1`，保存 HTML 并递增版本；读取时校验文件摘要。 | 不新增版本或返回 409。 |

`MetricService` 返回空结果、本期缺日未确认、独立复算不一致或成品核验失败时，当前 HTTP 层都返回 422 且不新增版本。模型不可用时的纯表降级、`NeedsInput` 和对话入口尚未实现；`ReportRenderer.renderTable` 将来也必须通过同一成品核验。核验器异常应停止交付，HTTP 层应显式失败，不能把它当成模型超时。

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

上表同时约定了后续任务的口径。当前已实现的是月度有效成交额、订单数、均单、退款率、环比、同比、日趋势和品类占比；周报、Top N 排名和显著波动尚未实现，当前月报展示全部组别，`topN` 必须为空。

Java 使用 `BigDecimal`，MySQL 金额用 `DECIMAL(18,2)`。在展示时按 `HALF_UP` 将金额和百分数保留两位。筛选前先检查日期覆盖。缺日且未确认完整时暂停发布。缺基期或分母为零时显示“—”，不写增长结论。本期筛选无记录时提示改选，有记录但全部取消或全退时，成交额和成交单数为零。

## 代码与接口

源码位于 [org.example.salesreportagent](src/main/java/org/example/salesreportagent)。使用 Java 21、Spring Boot 4.1.3、Spring AI 2.0.2、MyBatis-Plus 3.5.16、Lombok、MySQL 8.0。依赖版本见 [pom.xml](pom.xml)，运行设置见 [application.yaml](src/main/resources/application.yaml)。

> **代码风格约定**　课程项目优先简单可读：按功能分包（`session`、`dataset`、`metric`、`report`），单表实体和 Mapper 放在各自的 `persistence` 子包；单表增删改查用 MyBatis-Plus 的 `entity` + `mapper`（`BaseMapper`），SQL 不写进 Service；实体用 Lombok `@Data`，不再手写 getter/setter；控制器和服务直接写具体类，不做接口 + 实现分离；接口返回的数据对象用 `record`；只有尚未接入的智能体规划/工具保留接口约定。IDEA 需启用 Lombok 插件（新版已内置）。

| 位置 | 已有内容 | 接下来要做的事 |
| --- | --- | --- |
| `common` | [ApiError](src/main/java/org/example/salesreportagent/common/ApiError.java)、[GlobalExceptionHandler](src/main/java/org/example/salesreportagent/common/GlobalExceptionHandler.java)、[HelloController](src/main/java/org/example/salesreportagent/common/HelloController.java) 和 [LocalFileStore](src/main/java/org/example/salesreportagent/common/LocalFileStore.java)；统一错误响应、演示接口和带摘要校验的文件存取。 | 按需补充校验类异常。 |
| `session`、`session/persistence` | [ReportSession](src/main/java/org/example/salesreportagent/session/ReportSession.java)、[SessionController](src/main/java/org/example/salesreportagent/session/SessionController.java)、[SessionService](src/main/java/org/example/salesreportagent/session/SessionService.java)；`SessionEntity`、`ChatMessageEntity` 及对应 Mapper。 | 接入对话发送、消息编排和请求去重（任务 12–15）。 |
| `dataset`、`dataset/persistence` | [DatasetController](src/main/java/org/example/salesreportagent/dataset/DatasetController.java)（`GET /datasets/current`、上传、确认）、[DatasetService](src/main/java/org/example/salesreportagent/dataset/DatasetService.java)、[CsvOrderParser](src/main/java/org/example/salesreportagent/dataset/CsvOrderParser.java)；`DatasetEntity`、`DatasetMapper`、[OrderSnapshotStore](src/main/java/org/example/salesreportagent/dataset/persistence/OrderSnapshotStore.java)。 | Excel 和只读视图接入时扩展示例来源；复杂查询才进 Mapper，不在 Service 拼 SQL。 |
| `metric` | [MetricController](src/main/java/org/example/salesreportagent/metric/MetricController.java)、[MetricService](src/main/java/org/example/salesreportagent/metric/MetricService.java)、[MonthlyCells](src/main/java/org/example/salesreportagent/metric/MonthlyCells.java)。 | 周报、经营分析和异常识别在任务 16–20 扩展。 |
| `report` | [ReportController](src/main/java/org/example/salesreportagent/report/ReportController.java)（prepare/publish、版本、单元格和 HTML）、[ReportService](src/main/java/org/example/salesreportagent/report/ReportService.java)、[ReportPreparationService](src/main/java/org/example/salesreportagent/report/ReportPreparationService.java)、[ReportArchiveService](src/main/java/org/example/salesreportagent/report/ReportArchiveService.java)、[MonthlyRequest](src/main/java/org/example/salesreportagent/report/MonthlyRequest.java)、[PreparedReport](src/main/java/org/example/salesreportagent/report/model/PreparedReport.java)；`persistence` 下的 `ReportEntity`/`ReportMapper`，`render` 下的 `ReportRenderer`/`ReportText`，`validation` 下的 `SpecValidator`/`SnapshotVerifier`/`ReportOutputVerifier`。 | 接前端与对话编排；补纯表降级入口和更多模板。 |
| `domain` | [DatasetSnapshot](src/main/java/org/example/salesreportagent/domain/DatasetSnapshot.java)、[ReportSpec](src/main/java/org/example/salesreportagent/domain/ReportSpec.java)、[ReportContext](src/main/java/org/example/salesreportagent/domain/ReportContext.java)、[ReportCell](src/main/java/org/example/salesreportagent/domain/ReportCell.java)、[SalesOrder](src/main/java/org/example/salesreportagent/domain/SalesOrder.java)。 | 保持模型方案、本地实值和计算结果的边界；用 `inputKeys` 关联比例的原值。 |
| `agent`、`config` | [SchemaTool](src/main/java/org/example/salesreportagent/agent/SchemaTool.java) 可通过 Spring AI 本地回调查询标准字段；`ReportPlanner`、`ReportTools` 已保留接口约定。 | 接入真实模型，限制工具权限和预算，验证外发请求。 |

### HTTP 接口状态

除第一行外，以下均为 `/api/sessions` 下的相对路径。缺少参数、文件类型错误或未知 JSON 字段返回 400；找不到任务、上传记录、快照或报表版本返回 404；已有快照冲突或文件摘要不符返回 409；超限返回 413；字段、记录、筛选、缺日或报表核验不通过返回 422。

| 方法和路径 | 意图 |
| --- | --- |
| `POST /api/sessions`、`GET /api/sessions` | 创建任务、列出任务 |
| `GET /{sessionId}/messages`、`POST /{sessionId}/messages` | GET 可读历史。POST 暂时返回 501。 |
| `GET /{sessionId}/datasets/current` | 恢复已确认数据集的月份和维度取值，供表单回填。 |
| `POST /{sessionId}/datasets` | 上传 CSV，返回映射候选和问题 |
| `POST /{sessionId}/datasets/{uploadId}/confirm` | 确认映射并冻结快照 |
| `GET /{sessionId}/metrics/monthly` | 读取已确认快照，返回月度指标、日趋势、品类占比和来源。 |
| `POST /{sessionId}/reports/prepare` | 计算并独立复算月报数据，不发布、不写文件。 |
| `POST /{sessionId}/reports` | 生成离线 HTML，核验通过后发布为新版本；返回 `{"version": n}`。 |
| `GET /{sessionId}/reports` | 已核验版本列表。 |
| `GET /{sessionId}/reports/{version}` | 读取某版本的已核验数据（`PreparedReport`）。 |
| `GET /{sessionId}/reports/{version}/cells/{key}` | 核对某一版本的指定数字及其来源。 |
| `GET /{sessionId}/reports/{version}/artifact` | 获取该版本已核验的 HTML；`?download=true` 作为附件下载。 |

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
| `.\mvnw.cmd "-Dtest=ReportRendererTests,ReportServiceTests" test` | 4 项离线 HTML 渲染与成品核验测试（自包含页面、受控措辞、改一分钱、期间错绑、额外数字、漏项、图表篡改、纯表渲染）和 2 项发布编排测试（核验失败不落库）。 |
| `.\mvnw.cmd "-Dtest=ReportPreparationTests,MonthlyMetricServiceTests" test` | 3 项月报准备/独立复算和 5 项月度指标测试：筛选引用、缺日确认、零分母与错误注入。 |
| `.\mvnw.cmd "-Dtest=OrderSampleAcceptanceTests,AcceptanceCaseCatalogTests" test` | 21 项订单样本验收和 5 项 32 条用例目录守卫。 |
| `.\mvnw.cmd test` | 默认跳过需要 MySQL 的测试，53 项通过；`verify` 还会打包。 |
| 开启 `REPORT_DB_TEST=true` 后执行 `verify` | 66 项全部运行，其中 13 项数据库集成测试：[ReportControllerTests](src/test/java/org/example/salesreportagent/report/ReportControllerTests.java)（发布、版本、会话隔离、文件篡改）、[DatasetControllerTests](src/test/java/org/example/salesreportagent/dataset/DatasetControllerTests.java)（导入与指标）、[ReportDatabaseTests](src/test/java/org/example/salesreportagent/ReportDatabaseTests.java)（约束与授权）、[SessionServiceTests](src/test/java/org/example/salesreportagent/session/SessionServiceTests.java)（会话读写）。测试写入会回滚。 |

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

当前共 66 项工程测试，其中 13 项需要真实 MySQL，其余 53 项无需数据库。课程还需独立评测实际生成的文件、真实工具调用和耗时。按项目计划准备 32 条用例，其中 24 条开发期可见、8 条留验。记录版本、输入、预期、实际、失败原因和复测结果。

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

**任务 10 的后端已完成并实测。** 表单月报的离线 HTML、独立复算、成品核验、版本发布和旧版保留都已接通；`ReportRendererTests` 覆盖了改一分钱、期间错绑和插入未登记数字。任务 11 还需制作面向验收的独立错误注入材料；任务 12–15 接入会话发送、真实工具调用和三栏工作台。不能把月度预览直接当作核验通过的报表。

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
2. **沿着代码核实。** 从 [ReportController](src/main/java/org/example/salesreportagent/report/ReportController.java) 的 `/reports` 入口进入，沿 `ReportService`、`ReportPreparationService`、`MetricService`、`SnapshotVerifier`、`ReportRenderer`、`ReportOutputVerifier`、`ReportArchiveService` 阅读，再查建表 SQL。已有方案保留四张业务表。旧资料中的 `report_version`、`report_cell` 和 `runMetric` 返回聚合值给模型的做法不适用于当前工程。
3. **用证据更新进度。** 对新增行为补测试，记录实际执行的命令、结果和未验证部分。如果实现、接口或运行方式变化，同步修订本页。向其他模型提供本 README、相关接口与测试即可，不要附带 `.env` 或真实业务数据。

项目资料位于 [docs](docs/) 目录。课程作业原文由课程组另行提供。

- 作业十二和通用提交要求决定[验收范围](#课程验收清单)。
- [项目 PRD](docs/电商销售报表智能体-PRD.md) 约定交互、口径与边界。[28 项任务表](docs/电商报表-28项任务录入表.md) 和 [进度看板](docs/电商报表-28项任务进度看板.html) 用于分工。
- [开题阶段的主流程方案](docs/开题阶段/docs/03-对话式报表智能体-方案确认与处理链路.md) 说明规划、多轮修改和核验的设计缘由。[原型样报](docs/开题阶段/sample/report_sample.html) 用于参考版式，其样例程序的校验结果不能计入本工程评测。
- [团队协作与 Gitee 使用指南](docs/团队协作与Gitee使用指南.md) 说明每天开工/收工、分支、提交、Pull Request 和冲突处理流程。
