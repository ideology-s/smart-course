# Python 课程的 Dify 工作流

[打开交互画布](index.html) · [本机 Dify 工作室](http://localhost/apps)

## 本机已发布

在 [Dify 工作室](http://localhost/apps) 中搜索「Python · 」。七个新应用均已发布并启用服务 API，公开站点保持关闭。以下画布仅适用于本机工作区，需先登录。要在其他电脑上查看流程，可以打开[离线画布](index.html)。

[实验报告批改](http://localhost/app/c6e89d35-a55d-4b0d-86a3-0060f5944609/workflow) · [简答题批改](http://localhost/app/7c0a16b6-8fe3-4b62-9116-6a471e9eace7/workflow) · [知识图谱](http://localhost/app/34b8357d-6316-482f-be0a-54347fc8bdb2/workflow) · [课程目录](http://localhost/app/f424a2ec-3f5b-459d-894d-916ee35570a4/workflow) · [智能组卷](http://localhost/app/21da5f79-665a-4d27-8736-58db19937666/workflow) · [学习建议](http://localhost/app/3d567e49-880c-496e-a1e1-c74adb035080/workflow) · [学习助理](http://localhost/app/89f8883e-00fb-4bf5-8f0d-1a27604f4a9a/workflow)

完成新版联调后，已删除旧版聊天应用和六条课程工作流，旧密钥已失效。删除前已核对并保留 17 份旧版工作流定义的本机加密备份。删除后已核验新版七个应用的发布版本、Spring 路由和接口鉴权。Windows 当前用户通过 DPAPI 保存七把独立的应用密钥，文件为 `backend/config/.env.dify.dpapi`。备份为同目录下的 `.env.dify.original.dpapi`。两者都由 Git 忽略，均未打入工作流包。备份只覆盖原应用的工作流定义，不替代完整数据库和凭据备份。

### 启动项目后端

保持 Dify Docker 服务运行，并按项目说明配置课程数据库。在项目根目录使用 PowerShell 运行以下命令。

```powershell
.\backend\scripts\Dify.ps1 -Mode Check
.\backend\scripts\Dify.ps1 -Mode Start
```

Check 只读本机密钥状态。Start 使用 Spring 的 `dify` 配置和 `http://127.0.0.1/v1`，在子进程中覆盖旧的应用绑定。若已有后端占用同一端口，先停止该进程。全局开关 `AI_ENABLED=false` 仍会禁用 AI。按 Ctrl+C 可停止后端。旧配置中的原应用密钥已失效，使用 Dify 时请通过上述脚本启动。不要同时运行 Gemini 直连启动器。

### 本次联调结果

- Spring 实际配置与路由核对 7/7 通过，Dify 接口鉴权 7/7 通过。六条工作流各执行一次空材料分支，均成功返回复核标记，HTTP 模型节点执行次数为 0。
- 仅用虚构的《Python 列表筛选实验》调用一次真实 Gemini。项目的 `GradingEngine → AiRouter → DifyGatewayService` 走已发布的报告工作流，执行 10 个节点，耗时 3.29 秒。唯一的 HTTP 模型节点返回 200，未重试。Java 复核了证据原文、四维评分、知识点覆盖和总评。
- 内容相关性 95、逻辑结构 90、知识点覆盖度 95、创新性 90。权重依次为 30%、25%、30%、15%，加权为 93/100，折合 **46.50/50**。该结果只用于验证，未读写学生成绩。
- 此次使用后端服务层及虚构正文，未通过 Web 上传 PDF 或 Word，未启动课程业务库进行回写。其余六个场景在下一轮单独验证。

### 简答题 1.3 已通过真实联调

本次使用虚构题号 92001，要求说明 Python 列表与元组的可变性并各举一例。两次请求的题目、学生回答、教师评分点和系统提示完全一致。未读取真实学生提交，也未写入课程成绩。

| 版本 | 实际结果 | 工作流耗时 | Gemini 返回用量 |
|---|---|---:|---:|
| 1.2 | HTTP 200，分段响应被存为附件，正文为空，解析中止 | 7.86 秒 | 1,017 Token |
| 1.3 | HTTP 200，JSON 正文完整，后端验分通过 | 4.30 秒 | 1,010 Token |

1.2 收到 13 段数据。Dify 将 `text/event-stream` 响应保存为 5,875 字节的 `.bin` 附件，解析节点只读取 `body`。从该虚构题目的附件恢复并回放响应后，验证了两个得分点均有原文证据。

1.3 只调整 Dify 的 HTTP 节点和解析节点，改为 `generateContent` 返回普通 JSON。保留 1.2 的评分规则、题号关联和生成上限。解析要求完整的 STOP 结束标记，遇到空正文或截断响应时停止评分。应用 ID、密钥及其他六个应用未变。

Java 服务层通过 `GradingEngine → AiRouter → DifyGatewayService` 调用 1.3。八个执行节点成功，Gemini 节点耗时 3.05 秒。列表可变性与示例 5/5，元组可变性与示例 5/5，Java 复核得分点、分值、原文和评语后确认 **10/10**。本轮两次请求均无自动重试，合计 2,027 Token。该结果验证了此虚构样例，首两版外部断连的具体原因未能确定。

### 历史记录 · 其余六项首次联调

同一台电脑加载 Spring 的 `dify` 配置，以项目的 `AiRouter`、`DifyGatewayService` 和已发布的工作流逐项测试。六个场景各执行一次，未重试。Dify 中六次 HTTP 节点执行分别对应这六个场景。五份有效响应的 `modelVersion` 均为 `gemini-3.1-flash-lite`，并通过 Java 结果校验。表内耗时取自 Dify 工作流记录，不含批次间的限流等待。

| 场景 | 虚构材料 | Dify 耗时 | Gemini HTTP | Java 验收 |
|---|---|---:|---|---|
| 学习助理 | 列表 `[3, 7, 11]` 的索引规则 | 2.47 秒 | 200 | 通过。回答索引从 0 开始，索引 1 的值为 7 |
| 简答题批改 | 列表与元组的可变性、示例及两项评分要点 | 57.87 秒 | 未收到响应 | 未通过。Java 业务码 502，无评分 |
| 课程目录 | 气温统计微课文本大纲 | 2.26 秒 | 200 | 通过。1 章、2 节，层级校验通过 |
| 知识图谱 | 列表、循环与求和的模拟教学资料 | 2.81 秒 | 200 | 通过。4 个节点、5 条关系 |
| 智能组卷 | 4 道候选题、题型与难度比例约束 | 5.34 秒 | 200 | 通过。单选、填空各 1 题，合计 20 分，覆盖指定知识点 |
| 学习建议 | 函数练习 45/100、视频覆盖率 25% | 1.88 秒 | 200 | 通过。1 个薄弱点、1 项资源、1 项任务和 3 个行动建议，资源和任务 ID 匹配 |

简答题工作流成功接收材料、校验题号与得分点、判断材料完整性并构建请求。第 5 个节点「调用 Gemini API」执行 57.42 秒后报 `Server disconnected without sending a response.`。没有返回 HTTP 状态码、答案或用量，无法确认服务商是否计费。仅凭这一条记录无法区分代理、网络或服务商断连。未执行后续评分和证据校验。

### 简答题批改排查经过

- 首次调用在第 5 个节点「调用 Gemini API」断连，节点耗时 57.42 秒。代理隧道已建立，未收到 Gemini HTTP 状态码。应用原先把所有失败工作流都当作 502 输出异常。
- 1.1 保留题目、作答、评分规则和证据要求，删除重复的结构声明，使用 [Gemini 分段结构化输出](https://ai.google.dev/gemini-api/docs/structured-output#streaming)。Dify HTTP 节点收完响应后，解析节点按顺序拼接文本，必须有 STOP 结束标记和完整 JSON。Java 仍然只接收最终结果。用同一道虚构题进行一次真实复测，节点在 100.53 秒后再次断连，工作流总耗时 101.90 秒。未收到上游 HTTP 响应，Java 已正确归类为 503 网络错误，无分数，未自动重试。
- 两次断连均早于配置的 110 秒读取超时。到 Google API 域名根路径的无凭证 HEAD 请求收到了 HTTP 响应，但这个检查无法验证生成服务。现有记录无法确定哪一端关闭了连接，也不能确认是否产生费用。
- 1.2 将模型输出分成题目评语、得分点、补充说明三张清单。Dify 按题号还原原来的接口格式，再检查分值与原文引用。单题且评分点不超过三项时，生成上限调整为 1,024 Token。大题量保留 3,072 Token。两个修改版本均保留原应用 ID 和密钥，其他六个应用未改动。
- 1.2 已用固定响应通过沙箱验证及 Java 服务层离线验分。覆盖分段截断、题号错配、重复题号和伪造证据。后续真实调用发现附件与正文不匹配，已在 1.3 中修复并复测通过。

以上为后端服务层联调。模拟了业务库、用户身份和教学材料，使用真实模型接口。组卷直接复用项目请求构造、候选题解析和约束校验，跳过保存事务。此次不覆盖浏览器操作、用户登录、业务库写入或成绩发布。此前报告批改的调用未重复执行。

## 工作流与输入

本机使用 Dify 1.15.0。下表中的原应用名称仅供对照。新版应用使用 DSL 0.6.0，采用 Dify HTTP 请求节点直连 Gemini，无需另装 Gemini 插件。程序使用 Dify 的自定义鉴权头，Google 凭据仅来自工作区 Secret 变量，文件中的值为空。

|新文件|对应原应用|输入|后端凭据变量后缀|
|---|---|---|---|
|[homework.yml](homework.yml)|AI作业视觉批改|homework_context|HOMEWORK_GRADING_WORKFLOW_KEY|
|[exam.yml](exam.yml)|AI智能批改|grading_context|EXAM_GRADING_WORKFLOW_KEY|
|[graph.yml](graph.yml)|知识图谱|course_context|KNOWLEDGE_GRAPH_WORKFLOW_KEY|
|[catalog.yml](catalog.yml)|目录生成|catalog_context|COURSE_CATALOG_WORKFLOW_KEY|
|[paper.yml](paper.yml)|AI智能组卷|paper_context|PAPER_GENERATE_WORKFLOW_KEY|
|[recommendation.yml](recommendation.yml)|个性化资源推荐|recommendation_context|LEARNING_RECOMMENDATION_WORKFLOW_KEY|
|[chat.yml](chat.yml)|聊天机器人|sys.query|APP_KEY|

## 迁移到其他工作区

1. 在 Dify 工作室选择从 DSL 文件创建应用，逐个导入表格中的文件。使用名称带有「Python · 」前缀的新应用，保留原来的草稿和发布版本。
2. 在每个新应用中设置 Secret 类型的 `GEMINI_API_KEY`。核对 HTTP 请求节点，目标为 Google 官方 `generativelanguage.googleapis.com` 的 `gemini-3.1-flash-lite`。七个应用均调用 `generateContent`。简答题使用 1.3 的 JSON 正文解析方式，无须设置 `alt=sse`。凭据通过 `x-goog-api-key` 自定义鉴权头引用。避免把凭据粘贴到提示词、代码或 URL 中。HTTP 节点启用 TLS 校验，关闭自动重试。
3. 先在草稿中测试不调用模型的分支。报告填写非空的 `system_prompt`，`homework_context` 填下方单行 JSON 字符串。预期流程进入「转交人工复核」，不会经过 HTTP 节点。简答题可用 `{"questions":[]}`。聊天应用会直接调用模型，不用它试空材料。
4. 确认应用只有授权人员可用，按需发布新版本。将各应用的服务凭据存入本机后端环境，变量名为 `SMART_COURSE_DIFY_` 加表中后缀。不要将 Gemini 凭据当成 Dify 应用凭据。不要开通公开访问或把真实学生材料作为调试样本。
5. 参照上方启动步骤。工作流包按源码目录组织，包含增量文件，需要配合完整的 smart-course 项目使用。

```json
{"weights":{"R":30,"L":25,"K":30,"I":15},"totalScore":50,"submitText":[]}
```

## 运行链路

六个工作流使用 `POST /v1/workflows/run`，均需传入 `system_prompt` 和上表对应的上下文字符串，输出 `data.outputs.result`。聊天使用 `POST /v1/chat-messages`，由后端构造 query，读取 answer。HTTP 节点显式调用模型，后续 Python 节点负责解析与校验。图谱和课程目录接收自然语言，另外四条业务工作流接收 JSON 字符串。

Java 负责提取 PDF、Word 正文，工作流只将结构化材料与评分规则发给模型。报告工作流检查四维权重，核验分数和引用片段，按总分换算。简答题工作流按题号验证得分点。只有教师复核、采用并发布后，学生才能看到新成绩。真实材料会经过本地 Dify 运行记录及 Google 模型，部署前请核对学校对数据处理、访问范围与日志保留的要求。

## 验证与复现

本次七份 DSL 已通过 Dify 1.15 容器内的节点类型、应用结构和字段校验。Dify Sandbox 已执行虚构报告、固定模型响应及缺材料分支。四维均为 80 分时换算为 40/50。此例仅用于核对计算。共 18 项 Python 离线测试、104 项后端相关测试通过。画布预览由 DSL 读取 67 个节点，点击节点不会触发接口。

在仓库根目录可使用已安装 PyYAML 的 Python 3 环境重新生成与测试。

```powershell
python -B backend/scripts/dify/build.py
python -B backend/scripts/dify/preview.py
python -B -m unittest discover -s backend/scripts/dify
```

`DifyReportSmoke` 是独立的 Java 手动测试入口。`--offline` 只生成虚构报告输入，`--once` 仅用于经授权的本机真实验证。常规单元测试不会调用模型。

`DifySceneSmoke` 是六项独立联调的测试入口，使用测试类路径并依赖启动脚本加载的本机环境。`--preflight` 在发送请求前停止。`--once` 每次启动会尝试全部六项，可能产生费用，不能用于单项补测。简答题专用的 `--exam-preflight` 仅在本机检查请求构造，`--exam-once` 会实际尝试一次简答题调用，运行前需要确认模型请求预算。