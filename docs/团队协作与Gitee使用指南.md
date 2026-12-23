# 团队协作与 Gitee 使用指南

> 适用对象：本项目全体组员。Gitee 是团队协作的主仓库：<https://gitee.com/hubber_fr/sales-report-agent>，默认分支是 `master`。功能进度、接口、项目结构和测试命令以 [README](../README.md) 为准。

> **每天的规定：** 开始工作前先同步 `master`；结束工作前必须提交并推送自己的功能分支到 Gitee。`master` 只通过 Pull Request 合入，不直接推送。

## 先看这些资料

| 资料 | 用途 |
| --- | --- |
| [README](../README.md) | 启动方式、HTTP 接口、项目结构、指标口径、测试与最新进度 |
| [PRD](电商销售报表智能体-PRD.md) | 产品目标、交互和边界 |
| [28 项任务录入表](电商报表-28项任务录入表.md) | 任务定义与分工 |
| [验收用例表](验收用例表-订单样本.md) | 样本验收场景与预期 |
| [任务进度看板](电商报表-28项任务进度看板.html) | 查看整体进度 |

项目当前已经能完成 CSV 预览与确认、月度指标计算、表单月报的离线 HTML 生成、独立复算、成品核验、版本发布和来源查询。真实模型对话、前端工作台和纯表降级入口尚未接入，发送对话消息暂时返回 501。最新状态以 README 顶部为准。

## 团队硬性约定

| 时间或场景 | 规定 |
| --- | --- |
| 每天开始 | 第一件事：同步 `master`，把最新主分支合入自己的工作分支。 |
| 每天结束 | 最后一件事：检查改动、运行测试、提交并推送自己的功能分支到 Gitee。未完成也推送到功能分支，不要合入 `master`。 |
| 每天无改动 | 不必制造空提交，但要确认本地与 `gitee/master` 同步，并在群里说明没有更新。 |
| 合入 `master` | 只能通过 Gitee 的 Pull Request，至少一名其他组员查看后合并。建议管理员给 `master` 开启保护分支，禁止直接推送。 |
| 每次提交 | 提交信息写清做了什么；不要提交 `.env`、密码、令牌、用户上传的订单、日志、`target/` 或 `data/`。 |
| 禁止操作 | 不要对 `master` 或其他人的分支强推；不要用 `git reset --hard` 清理看不懂的冲突；不要为了让 PR 通过而伪造测试结果。 |

## 首次准备（每台电脑做一次）

在 PowerShell 7 中执行：

```powershell
git clone https://gitee.com/hubber_fr/sales-report-agent.git
cd sales-report-agent
git config user.name "你的 Gitee 用户名或姓名"
git config user.email "你绑定 Gitee 的邮箱"
git remote -v
```

提交作者会按照 `user.name` 和 `user.email` 记录，请使用能对应到 Gitee 账号的信息。

### 确认 Gitee 远端名

团队部分开发机同时有 GitHub 的 `origin` 和 Gitee 的 `gitee`。新克隆的仓库默认只有一个叫 `origin` 的远端。本文所有命令都写 `gitee`，请先根据 `git remote -v` 确认：

- 如果指向 `gitee.com` 的远端已经叫 `gitee`，保持不变。
- 如果只有一个指向 `gitee.com`、名叫 `origin` 的远端，执行：

```powershell
git remote rename origin gitee
git fetch gitee
git branch --set-upstream-to=gitee/master master
```

- 如果本机同时配置了 GitHub 远端，保留原有 `origin`，不要把它改名为 `gitee`。

也可以不改远端名，之后把本文命令里的 `gitee` 全部换成你自己的 Gitee 远端名。

### 登录 Gitee

- HTTPS 方式首次推送会要求登录 Gitee；如果账号要求令牌，在 Gitee 的个人设置中生成私人令牌，把令牌当作密码使用。令牌只保存在本机凭据工具中，不要写进仓库、README 或群聊。
- 也可以使用 SSH：在 Gitee 的个人设置中添加本机 SSH 公钥，再把 Gitee 远端地址改为 `git@gitee.com:hubber_fr/sales-report-agent.git`。
- 检查访问是否正常：

```powershell
git ls-remote gitee
```

项目环境（JDK 21、Docker、启动脚本）和运行方式见 [README](../README.md) 的“快速启动”。本地开发不需要模型密钥。

## 每天开始：同步项目

以下命令都在 `sales-report-agent` 目录执行。每天至少同步一次，最好在打开 IDEA 之前完成。

1. 先看有没有昨天遗留的改动：

```powershell
git status
```

如果工作区有未提交的改动，先提交到自己的功能分支；暂时不想提交时使用：

```powershell
git stash push -u -m "wip"
```

稍后恢复：

```powershell
git stash pop
```

2. 更新本地 `master`：

```powershell
git switch master
git pull --ff-only gitee master
```

`--ff-only` 只允许快进更新。如果失败，说明本地 `master` 和远端分叉了；不要执行 `git reset --hard` 或 `git push --force`，先保留现场并在群里说明。

3. 切回自己的工作分支；还没有分支就新建一个：

```powershell
git switch feature/<任务号>-<简短描述>
# 分支不存在时新建：
git switch -c feature/<任务号>-<简短描述>
```

4. 把自己的分支更新到最新 `master`：

```powershell
git merge master
```

如果这个分支是多人共用，或者你在另一台电脑上也提交过，切换分支后先同步本分支，再合并 `master`：

```powershell
git pull gitee feature/<任务号>-<简短描述>
git merge master
```

5. 回到单机开发时恢复刚才暂存的改动：

```powershell
git stash pop
```

确认状态：

```powershell
git status
```

如果本机 Git 版本较旧、没有 `git switch`，可以把 `git switch 分支名` 换成 `git checkout 分支名`，把 `git switch -c 新分支` 换成 `git checkout -b 新分支`。

## 每天结束：提交并推送到 Gitee

每天结束前，即使任务还没完成，也要把当天进度提交到自己的功能分支并推送，方便其他人看到进展；未完成的功能不要合入 `master`。

1. 确认当前在正确的分支：

```powershell
git branch --show-current
```

2. 检查改动范围：

```powershell
git status
git diff
```

确认没有把 `.env`、密码、令牌、`data/`、`target/`、日志或不相关的文件带进来。需要提交的文件用 `git add` 明确添加，不建议在没看 `git status` 的情况下直接 `git add -A`。

3. 运行与改动相关的测试：

```powershell
.\mvnw.cmd test
```

只改文档可以不运行；改了 Java 代码至少要编译并通过相关测试。涉及数据库、报表发布或核验链路时，按 README 启动 MySQL 并设置 `REPORT_DB_TEST=true` 跑集成测试。写成新功能但暂时跑不通的测试，要在 PR 或群消息中明确说明。

4. 提交当天改动：

```powershell
git add <你修改的文件或目录>
git commit -m "feat: 完成任务10离线HTML生成与核验"
```

5. 推送到 Gitee：

```powershell
git push gitee feature/<任务号>-<简短描述>
```

功能分支第一次推送时使用 `-u`，之后直接 `git push gitee feature/<任务号>-<简短描述>` 即可：

```powershell
git push -u gitee feature/<任务号>-<简短描述>
```

6. 任务完成或可以让人查看时，在 Gitee 上创建或更新 Pull Request；未完成则继续在功能分支上推，不要合并到 `master`。

建议每天收工在群里报一行，格式可以很简单：

```text
今日：feature/10-report-html，已推送 Gitee
完成：离线 HTML 渲染和核验通过
验证：已运行 .\mvnw.cmd test，相关测试通过
明日：接入前端预览；阻塞：无
```

## 分支和提交信息怎么命名

一个分支只做一件事，分支名尽量用任务号加简短英文，例如：

| 类型 | 分支示例 | 说明 |
| --- | --- | --- |
| 功能 | `feature/10-report-html` | 从 `master` 切出，完成后通过 PR 合入 `master` |
| 修复 | `fix/12-month-filter` | 修复某个已确认的问题 |
| 文档 | `docs/gitee-guide` | 只改文档 |

仓库里已经存在的任务分支可以沿用原名称，不必为了统一格式去改别人的分支名。

提交信息使用 `类型: 简短说明`：

| 类型 | 用途 | 示例 |
| --- | --- | --- |
| `feat` | 新功能 | `feat: 完成任务10离线HTML生成与核验` |
| `fix` | 修复问题 | `fix: 修复缺日时环比计算错误` |
| `docs` | 文档 | `docs: 补充项目结构说明` |
| `test` | 测试 | `test: 补充改一分钱和错绑期间的拦截用例` |
| `refactor` | 不改变行为的整理 | `refactor: 按功能拆分 report 包` |
| `chore` | 配置、脚本等杂项 | `chore: 更新本地启动脚本` |

## 在 Gitee 上发起 Pull Request

1. 打开 Gitee 仓库页面，进入 **Pull Requests**，选择新建 Pull Request。
2. 源分支选择自己的功能分支，目标分支选择 `master`。
3. 标题写任务或问题，例如 `[任务10] 离线 HTML 与独立核验`。描述按仓库里的 PR 模板填写，至少包括：
   - 关联任务或问题；
   - 原来是什么问题、这次改变了什么；
   - 涉及哪些模块；
   - 实际执行的验证命令和结果，未覆盖的部分写明原因；
   - 页面改动可贴截图，接口改动可贴脱敏后的请求和响应示例；
   - 是否有数据库、配置或接口兼容性变化。
4. 提交 PR 后请至少一名其他组员查看。审查者重点看改动范围、是否带入密钥或数据、测试证据是否真实、是否影响其他人的工作。
5. 收到修改意见后，继续在同一个功能分支提交并推送，PR 会自动更新；不要为每条意见新建一个分支。
6. 审查通过后合并到 `master`。如果 Gitee 提示可以删除源分支，可以一并删除。

合并后同步本地仓库：

```powershell
git switch master
git pull --ff-only gitee master
git branch -d feature/<任务号>-<简短描述>
```

管理员应在 Gitee 仓库设置中确认默认分支是 `master`，并建议开启 `master` 的保护分支（禁止直接推送、要求通过 Pull Request 合并）。即使暂时没有开启保护，也请按上述约定协作。

### PR 出现冲突时

不用重建分支，先在自己电脑上把最新 `master` 合进功能分支：

```powershell
git switch feature/<任务号>-<简短描述>
git fetch gitee
git merge gitee/master
```

然后打开冲突文件，搜索 `<<<<<<<`、`=======`、`>>>>>>>`，根据上下文保留正确代码，删除冲突标记，运行测试：

```powershell
.\mvnw.cmd test
git add <解决冲突后的文件>
git commit
git push gitee feature/<任务号>-<简短描述>
```

不要用“全部选我的”或“全部选对方的”方式盲目解决冲突；不确定时把冲突文件发给对应代码的作者或组员一起看。不要把“解决冲突”和“顺手完成新功能”混在一个提交里。

## 常见问题

| 现象 | 处理 |
| --- | --- |
| `Author identity unknown` | 执行 `git config user.name` 和 `git config user.email`，使用 Gitee 绑定的邮箱。 |
| 推送提示 `rejected`、`non-fast-forward` | 远端已有新提交。先 `git fetch gitee`，把远端分支合入或更新到本地，解决冲突后再推送，不要强推。 |
| `CONFLICT (content)` | 合并或拉取时出现冲突，按上面的“PR 出现冲突时”处理。 |
| 登录或权限失败 | 检查 `git remote -v` 是否指向正确仓库，确认 Gitee 账号权限；HTTPS 使用账号密码或私人令牌，SSH 需要已添加公钥。 |
| 测试被跳过 | 数据库集成测试需要 MySQL 和 `REPORT_DB_TEST=true`，按 README 启动本机 Docker/MySQL。 |
| 不小心把 `.env` 或数据文件加入了暂存区 | 先 `git restore --staged <文件>` 取消暂存，不要提交；已经推送的话立即告诉组员，并更换对应密码或令牌。 |
| 不确定当前在哪个分支 | 执行 `git branch --show-current` 和 `git status`；再决定提交、切换还是合并。 |

## 每日速查

```powershell
# 开工
git switch master
git pull --ff-only gitee master
git switch feature/<任务号>-<简短描述>
git merge master

# 收工
git status
.\mvnw.cmd test
git add <你修改的文件或目录>
git commit -m "feat: 简短说明"
git push gitee feature/<任务号>-<简短描述>
```

最后再提醒一次：**早上先同步 `master`，晚上必须把功能分支提交并推到 Gitee；`master` 只走 Pull Request。** 本文档的修改也按同样流程处理，提 PR 合入即可。
