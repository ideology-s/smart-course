# 智慧课程平台 API 接口文档
Python 编程与数据分析基础  |  教学评价与学情分析  |  V1.0

## 修订记录
| 版本 | 日期 | 范围 | 核对依据 |
|---|---|---|---|
| 1.0 | 2026-12-28 | Web 主应用、批改、成绩及子项目二 | Spring 映射、DTO、权限拦截、前端调用、隔离 MySQL 响应 |

## 第一章  项目与接口概述
本系统对一门 Python 课程提供多教学班的考核和学习分析。教学班承载成员、任务、考试、成绩与视频记录，知识点按课程维护。子项目二可读取教师负责班级的聚合结果和单人在班成绩。跨系统开发先读第二至四章和第十七章。

主应用运行时共有 169 条路径、207 个方法与路径组合。附录 D 为完整索引，openapi.json 可导入接口客户端。它基于运行服务导出，另补充动态对象、鉴权与二进制响应。接口中的编号是样例，来自隔离环境或合成示例。实际调用需使用本环境返回的编号。具体得分和统计按调用时的数据库快照决定。

边界包括 3 个未启用的旧路由，详见附录 C。可选 Kingbase 兼容模块不属于本版主应用契约。AI 章节以真实文件解析、受控模拟返回和教师确认后的数据说明格式，不承诺在线供应商一定响应。

## 第二章  接口调用规范
| 约定 | 使用方法 |
|---|---|
| 地址 | 本地 http://127.0.0.1:8080，路径均包含 /api。部署后替换为实际域名 |
| 内容类型 | 默认 application/json 与 UTF-8。文件上传 multipart/form-data，字段 file。导出为文件流 |
| 鉴权 | 除公开操作外携带 Authorization 请求头，值为 Bearer <ACCESS_TOKEN> |
| 参数 | {id} 是路径变量，不发送花括号。查询条件直接放 Query。同名数组可用重复键。中文搜索词需 URL 编码 |
| 主键 | ID 使用正整数 int64。不得假定课程、章节、节点、班级或试卷 ID 可以互换 |
| 时间 | 业务日期时间以 Asia/Shanghai 的本地 ISO 格式传输。视频事件时钟为 Unix 毫秒，统计区间为秒 |
| 分页 | page 从 1 开始，pageSize 为正整数。成绩簿缺省每页 20 条。按 total 遍历，不能只读取首屏 |
| 并发 | 保存试卷、答卷、权重或复核结果应回传对应 revision 或 version。冲突后刷新，不覆盖他人版本 |
| 成本 | 仅用户显式操作触发生成。导出、历史查询和反馈读取不应触发模型。超时先查状态，不自动重放写请求 |

## 第三章  身份认证与权限控制
POST /api/auth/login 接收 username、password 两个必填字符串，返回 data.token。登录凭证是服务端会话票据，最长 7 天，重启或注销后应重新获取。GET /api/auth/me 可核对当前身份。POST /api/auth/logout 结束会话。禁止把票据放进查询串。示例使用不可用的占位符。

```json
{"username":"demoTeacher","password":"<LOCAL_PASSWORD>"}
{"code":200,"message":"success","data":{"token":"<ACCESS_TOKEN>"}}
```

| 身份 | 授权边界 |
|---|---|
| 公开 | 登录、注册、验证码、重置密码及基础选项。邮件可关闭，关闭时不保证注册可用 |
| 教师 | 本人管理的班级及其学生、任务、成绩、资源。公共题与个人题的编辑权不同，目录维护另受授权名单限制 |
| 学生 | 只能访问本人所属范围。考试开始前不得取得完整答卷，作答态没有标准答案、评分依据或解析。成绩发布后才能获取反馈 |
| 子项目二 | 复用授权教师令牌，仅查询指定教学班。在班关系、教师归属和角色均由后端核对。没有匿名查询或通用管理员凭据 |

## 第四章  通用数据结构及错误处理
Java 的 ApiResponse 包裹 JSON 响应。调用方先判断 HTTP，再检查 code。业务异常可能保留 HTTP 200，权限过滤也可能直接返回 HTTP 401 或 403。成功无数据时 data 可以省略。字段缺失、null、空数组、真实零分要分别处理。以下是结构示例，每行独立。

```json
{"code":200,"message":"success"}
{"code":200,"message":"success","data":[]}
{"code":200,"message":"success","data":{"records":[],"total":0,"page":1,"pageSize":20}}
{"code":403,"message":"无权访问该数据"}
```

分页封装使用 records 或模块指定的 rows、students。读操作返回空集合时保持空态，不生成替代值。写操作仅在 code 为 200 时显示成功。文件接口先判断 Content-Type，遇到 JSON 时解析错误，避免将错误消息下载为 Excel。流式聊天按事件读取。

## 第五章  Python 课程与教学班
课程主数据是单例，章节 ID 由 catalogNodes 取得。多个班可共享同一门课，同一学生可以跨班选修。只传目标班级，不从客户端教师编号推断权限。

### 课程及章节
GET /api/course

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 成功响应 | courseName、catalogNodes 及修订信息 |

### 教师教学班列表
GET /api/classes

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | page 整数 默认 1，pageSize 整数 默认 10 |
| 成功响应 | records[] 中有 id、className、semester，分页见 total |

### 在班成员
GET /api/classes/{classId}/students

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 路径必填 | classId 整数 |
| 查询参数 | page 整数 默认 1，pageSize 整数 默认 10 |
| 成功响应 | records[] 中有 studentId、status、joinedAt |

### 我的课程
GET /api/student/courses

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 成功响应 | 本人课程与班级列表 |

### 学习目录
GET /api/student/courses/{classId}/outline

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 路径必填 | classId 整数 |
| 成功响应 | 取 data，对象按业务类型解析。成功无返回值时读取 code |

### 新建学生与批量导入
POST /api/teacher/students 未指定密码时生成随机初始密码，字段为 initialPassword。POST /api/teacher/students/import 接收 multipart/form-data 的 file（UTF-8 CSV）和可选 classId。成功返回 successCount、skippedCount、errors 与 initialPasswords 数组。每项含 studentNo 与 initialPassword。仅本次响应可见，不记录明文，安全交付本人后立即改密。
## 第六章  知识图谱与知识点
章节是教学目录，知识点是考核证据的关联对象。nodeCode 供导入匹配，nodeId 供业务请求。停用后保留历史引用，新增关联只接受有效节点。初始化或编辑需检查课程维护权限。

### 图谱节点与关系
GET /api/knowledge/graph

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | courseId 整数 |
| 成功响应 | nodes、edges、counts（按节点 ID 记录引用数） |

### 新增课程知识点
POST /api/knowledge/nodes

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 请求体 | JSON · courseId 整数、catalogNodeId 整数、nodeName 字符串、nodeCode 字符串、description 字符串、difficulty 字符串、status 字符串、prerequisiteIds 整数[]、relatedIds 整数[]、parentId 整数 |
| 成功响应 | id、createdAt、updatedAt、deleted、courseId、catalogNodeId、nodeName、nodeCode、description、difficulty、level、parentId、sourceType、status |

### 引用下钻
GET /api/knowledge/nodes/{nodeId}/associations

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 路径必填 | nodeId 整数 |
| 成功响应 | questions、resources、tasks、papers |

## 第七章  题库管理
题目需关联有效 knowledgeNodeIds。旧题命中 unlinked=true 时先补充知识点，不能直接入卷。筛选 questionType、difficulty、keyword 可叠加。导入先校验再确认，逐行检查 errors，修正后重新预检。

### 多条件检索
GET /api/questions

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | page 整数 默认 1，pageSize 整数 默认 10，classId 整数，questionType 字符串，difficulty 字符串，keyword 字符串，catalogNodeId 整数，knowledgeNodeIds 整数[]，match 字符串 默认 any，unlinked 布尔 默认 False |
| 成功响应 | records、total、page、pageSize。题号 id，关联状态见 validKnowledgeNodeIds 与 invalidKnowledgeNodeIds |

### 建立题目
POST /api/questions

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 请求体 | JSON · classId 整数、catalogNodeId 整数、questionType 字符串、stem 字符串、options 字符串[]、answer 字符串、analysis 字符串、difficulty 字符串、score 数值、codingLanguage 字符串、testCases 字符串、knowledgeNodeIds 整数[]、createdBy 整数 |
| 约束 | 至少提供题型、章节、题干、有效知识点、答案、难度和正分值。选择题另需选项。 |
| 成功响应 | id、createdAt、updatedAt、deleted、knowledgeNodeIds、knowledgeNodeNames、validKnowledgeNodeIds、invalidKnowledgeNodeIds、courseId、classId、catalogNodeId、questionType、stem、optionsJson、answerJson、analysis、difficulty、score、codingLanguage、judgeConfigJson、status |

### Excel 校验与导入
POST /api/questions/import

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | confirm 布尔 默认 False |
| 请求体 | multipart/form-data · file 字符串 |
| 约束 | file 必填。confirm=true 会写库，预检成功后再执行。 |
| 成功响应 | rows[].errors、valid、imported。confirm=false 只预检 |

### 导出选定题目
POST /api/questions/export

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 请求体 | JSON · questionIds 整数[] |
| 成功响应 | Excel 工作簿二进制流 |

## 第八章  试卷与自动组卷
先求解再保存试卷。优先约束题型数量、分值、知识点、排除项与难度。feasible=false 时向教师展示 reason 和 messages，禁止按成功处理。规则算法与 AI 组卷是独立入口。

### 规则组卷
POST /api/papers/generation

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 请求体 | JSON · totalScore 整数、types 对象、difficultyRatios 对象、catalogNodeIds 整数[]、knowledgeNodeIds 整数[]、requiredNodeIds 整数[]、excludedPaperIds 整数[]、excludedQuestionIds 整数[]、lockedQuestionIds 整数[]、source 字符串 |
| 约束 | 常用 totalScore、types、difficultyRatios。可选 requiredNodeIds、excludedPaperIds、lockedQuestionIds、seed。 |
| 成功响应 | feasible、reason、messages、available、difficultyTargets、seed、questions、summary |

### AI 组卷前的班级分析
GET /api/papers/ai-weaknesses?classId=17

仅本课程的任课教师可查。按当前在班学生已发布、计分且批改完整的考试记录计算，以考试发布时的知识点快照为准。没有有效作答的知识点不参与判断。

响应中的 `classId`、`className` 标识分析对象，`assessedCount` 是有成绩的知识点数。`weakPoints` 各项含 `nodeId`、`name`、平均掌握度 `average`（百分数）、有效人数 `valid`、低于 60% 的人数 `weakCount` 和小样本标记 `small`。平均掌握度低于 60% 或至少半数有效学生低于 60% 时列入。先列样本充分的知识点，各组按掌握度升序。少于两次考试、两道题、三名学生或有效人数不足全班一半时标为小样本，仅作参考。

### AI 组卷
先调用 `POST /api/papers/ai-preview` 生成预览。教师可以多次修改，只有确认时才创建试卷和题目关联。原 `/api/papers/ai-generate` 已停用。

| 组卷方向 `focusMode` | 输入与选题方式 |
| --- | --- |
| `BALANCED` | 默认均衡覆盖，兼容原有请求。 |
| `CLASS_WEAKNESS` | 必传 `classId`，可用 `focusText` 补充要求。后端重新分析成绩，只向模型提供候选题涉及的薄弱点汇总。 |
| `TEACHER_FOCUS` | 必填 `focusText`，如“侧重列表切片与字典遍历，重点考查代码输出”。没有直接文字匹配时由模型根据题干和知识点名称判断。 |

教师输入最多 300 字。示例请求如下。

```json
{
  "focusMode": "CLASS_WEAKNESS",
  "classId": 17,
  "focusText": "加强代码阅读",
  "paperTitle": "Python 巩固练习",
  "durationMinutes": 60,
  "totalScore": 100,
  "questionTypeCounts": {"single": 6, "multiple": 2, "fill": 4, "short": 2},
  "difficultyRatios": {"easy": 0.4, "medium": 0.4, "hard": 0.2},
  "knowledgeNodeIds": []
}
```

题量为 1 至 100，难度比例之和为 1。知识点范围留空可从本课程公共题库和教师可用的自建题中选择。指定范围后，每道题至少关联其中一个知识点，整卷须覆盖全部指定知识点。班级模式下，范围内须有可用薄弱点且至少命中一道题。优先题充足时要求题量过半，题型、难度或题库限制下以可行组合的命中量为准。无成绩、无薄弱点、条件冲突时返回 400 并提示调整。校验失败不保存试卷。

预览返回 `previewId`、`paperTitle`、`durationMinutes`、`totalScore` 和按题号排列的 `questions`。每题含题库编号 `id`、题干、题型、难度、选项、答案、解析、知识点和本卷分值 `questionScore`。答案和解析仅供教师预览，不发送给模型。

- `POST /api/papers/ai-revise` 接收 `{"previewId":"当前预览编号","prompt":"把第 3 题换成列表切片题"}`。每轮修改要求为 1 至 300 个字符。模型参考当前选题、分值和最近五轮要求，在原条件内调整。成功后返回完整的新预览和新的 `previewId`，旧编号失效。修改失败可继续使用当前预览。
- `POST /api/papers/ai-confirm` 接收 `{"previewId":"最新预览编号"}`。服务端核对题目可用性、内容和知识点后按预览顺序保存，返回课程试卷。确认时不调用模型，不自动发布。创建人取当前登录教师，班级仅用作分析依据。`ruleJson` 记录原始组卷条件、最低重点题量 `minPriorityCount`、实际命中题号 `matchedQuestionIds` 和最终选题。

预览仅限创建教师使用，每一版自生成起在服务端内存中保留 1 小时，服务重启后失效。确认成功后该编号不能重复使用。预览失效或题目内容变化时返回 409，请重新生成预览。

### 保存试卷
POST /api/papers

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 请求体 | JSON · paperTitle 字符串、durationMinutes 整数、generateType 字符串、status 字符串、totalScore 整数、questions 对象[] |
| 约束 | paperTitle、questions、totalScore、durationMinutes 及组卷方式。题目 ID 不可重复，分值合计匹配总分。 |
| 成功响应 | id、createdAt、updatedAt、deleted、status、revision、instructions、summaryJson、courseId、classId、paperTitle、generateType、totalScore、durationMinutes、ruleJson、createdBy |

### 知识点覆盖
GET /api/papers/{id}/coverage

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | id 整数 |
| 成功响应 | paperId、questionCount、totalScore、knowledgeCount、chapterIds、unlinkedQuestionCount、hasSnapshot、nodes、questions |

### 规则求解样例
```json
{
  "totalScore": 100,
  "types": {
    "SINGLE": {
      "count": 8,
      "score": 4
    },
    "MULTIPLE": {
      "count": 4,
      "score": 5
    },
    "JUDGE": {
      "count": 4,
      "score": 2
    },
    "FILL": {
      "count": 2,
      "score": 5
    },
    "SHORT": {
      "count": 2,
      "score": 15
    }
  },
  "difficultyRatios": {
    "EASY": 30,
    "MEDIUM": 50,
    "HARD": 20
  }
}
```

实测返回 20 题，简单 6、中等 10、困难 4。按 questions 数组中的 id 和 questionScore 保存。无解时不发布。
## 第九章  考试发布与在线答题
教师发布 READY 试卷后保留发布快照。每次业务发布生成唯一 requestId，网络重试复用同一个值。每个目标班包含独立起止时间。学生开始考试后离开页面仍计时，保存后取新 revision，交卷前核对题目。

### 按班级发布考试
POST /api/papers/{paperId}/publish

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | paperId 整数 |
| 请求体 | JSON · revision 整数、requestId 字符串、taskTitle 字符串、description 字符串、durationMinutes 整数、counted 布尔、scoreComponent 字符串、targets Target[]、catalogNodeId 整数、knowledgeNodeIds 整数[] |
| 约束 | 必传 revision、requestId、taskTitle、durationMinutes、targets。截止晚于开始。 |
| 成功响应 | 各班新建的任务 ID 数组。后续使用 taskId |

### 开始或恢复作答
POST /api/student/exams/{taskId}/start

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 路径必填 | taskId 整数 |
| 成功响应 | taskId、paperId、title、instructions、totalScore、durationMinutes、attemptId、revision、status、startedAt、expiresAt、remainingSeconds、questions、answers |

### 保存答案
PUT /api/student/exams/{taskId}/answers

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 路径必填 | taskId 整数 |
| 请求体 | JSON · attemptId 整数、revision 整数、answers Answer[] |
| 约束 | 传 attemptId、revision、answers。保存成功取新版本。 |
| 成功响应 | taskId、paperId、title、instructions、totalScore、durationMinutes、attemptId、revision、status、startedAt、expiresAt、remainingSeconds、questions、answers |

### 交卷
POST /api/student/exams/{taskId}/submit

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 路径必填 | taskId 整数 |
| 请求体 | JSON · attemptId 整数、revision 整数、answers Answer[] |
| 约束 | 必传 attemptId、revision、answers。题目 ID 必须来自当前试卷。 |
| 成功响应 | taskId、paperId、title、instructions、totalScore、durationMinutes、attemptId、revision、status、startedAt、expiresAt、remainingSeconds、questions、answers |

## 第十章  作业提交与文件
先上传文件，再将返回的 fileUrl 和 fileName 传给任务提交接口。只接受本人有权使用的文件。上传成功不等同于提交完成。解析依赖文件真实格式及可提取文字，图片扫描件、损坏或加密文档应人工复核。

### 教师建立作业
POST /api/tasks

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 请求体 | JSON · classId 整数、catalogNodeId 整数、creatorId 整数、taskTitle 字符串、taskType 字符串、description 字符串、resourceIds 整数[]、knowledgeNodeIds 整数[]、paperId 整数、startAt 字符串、deadlineAt 字符串、submitMethod 字符串、totalScore 数值、scoreComponent 字符串、allowLateSubmit 布尔、status 字符串、videoThreshold 整数、gradingRubric 对象 |
| 约束 | classId、taskType、taskTitle 必填。时间有序，totalScore 为正，示例见第十八章。 |
| 成功响应 | id、createdAt、updatedAt、deleted、classId、catalogNodeId、paperId、creatorId、taskTitle、taskType、description、resourceIdsJson、knowledgeNodeIdsJson、startAt、deadlineAt、scoreComponent、submitMethod、totalScore、allowLateSubmit、status、videoThreshold |

### 上传个人附件
POST /api/files/upload

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 请求体 | multipart/form-data · file 字符串 |
| 约束 | file 为必需二进制字段。传输上限由服务端和代理共同限制，不能直接提交本机绝对路径。 |
| 成功响应 | fileUrl、fileName、fileSize 和 mimeType |

### 提交作业
POST /api/tasks/{taskId}/submissions

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 路径必填 | taskId 整数 |
| 请求体 | JSON · studentId 整数、submitText 字符串、submitFileUrl 字符串、submitFileName 字符串 |
| 约束 | 正文与附件按任务要求至少提交一种。学生身份使用登录态。 |
| 成功响应 | id、createdAt、updatedAt、deleted、taskId、studentId、submitText、submitFileUrl、submitFileName、submitExtraJson、submitAt、status、score、teacherComment、gradedBy、gradedAt、aiResultId |

### 教师查看提交
GET /api/tasks/{taskId}/submissions

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | taskId 整数 |
| 成功响应 | TaskSubmission[] 列表，逐项字段见 OpenAPI |

## 第十一章  成绩管理
成绩簿按教学班读取数据库记录。教师发布前先预览缺交及未批数量，处理缺交时显式选择 ZERO 或 EXEMPT。发布前学生端隐藏教师草稿及未公开得分。gradebook/record 用于单项核对。

### 成绩簿与分布
GET /api/gradebook

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，keyword 字符串，taskType 字符串，taskId 整数，status 字符串，minScore 数值，maxScore 数值，studentId 整数，page 整数，pageSize 整数，sort 字符串 |
| 成功响应 | classId、className、semester、version、weights、defaults、students、total、page、pageSize、stats、tasks、trend |

### 单项成绩
GET /api/gradebook/record

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，taskId * 整数，studentId 整数 |
| 成功响应 | 该任务得分、状态、时间与允许公开的答题信息 |

### 修改分项权重
PUT /api/gradebook/weights

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | classId * 整数 |
| 请求体 | JSON · weights WeightInput[]、version 整数 |
| 约束 | 使用当前 version，weights 中 label 与班级分项一致，value 合计 100。 |
| 成功响应 | classId、className、semester、version、weights、defaults、students、total、page、pageSize、stats、tasks、trend |

### 发布预检
GET /api/teacher/grades/publication

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人管理班级 |
| 查询参数 | taskIds * 整数[] |
| 成功响应 | 按任务返回 expected、submitted、graded 与缺交清单 |

### 确认发布
POST /api/teacher/grades/publication

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人管理班级 |
| 请求体 | JSON · taskIds 整数[]、missingPolicy 字符串 |
| 约束 | taskIds 非空，缺交策略由教师决定，未批完或教学时间未结束时先处理冲突。 |
| 成功响应 | 按任务返回发布处理结果，再读取成绩簿核实 |

### 导出成绩簿
GET /api/gradebook/export

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，keyword 字符串，taskType 字符串，taskId 整数，status 字符串，minScore 数值，maxScore 数值，studentId 整数，page 整数，pageSize 整数，sort 字符串 |
| 成功响应 | Excel 工作簿二进制流 |

### 综合成绩复核
样本学生的作业得分 100.5/160，测验 185/300，考试 64/100。三项权重为 30、20、50。保留中间精度后，阶段成绩为 18.84375 + 12.33333… + 32 = 63.18。未满足全部条件时 finalScore 为空。
## 第十二章  知识点学情分析
从已发布题目得分、满分与考核时的知识点关联取证。章节按同一证据集合汇总，不按班级总分反推知识点。无证据显示暂无数据。omitted 和 unlinked 标明证据缺失，不能当作零分。

### 班级或个人画像
GET /api/mastery

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，studentId 整数，taskId 整数 |
| 成功响应 | classId、className、courseId、individual、students、tasks、chapters、nodes、edges、omitted、unlinked |

### 学生与知识点矩阵
GET /api/mastery/heatmap

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，taskId 整数，chapterId 整数，keyword 字符串，page 整数 默认 1，pageSize 整数 默认 15 |
| 成功响应 | page、pageSize、total、nodeIds、rows |

### 知识点学生和题目下钻
GET /api/mastery/nodes/{nodeId}

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 路径必填 | nodeId 整数 |
| 查询参数 | classId * 整数，studentId 整数，taskId 整数 |
| 成功响应 | node、description、relatedQuestions、resources、students、questions、answers |

教师查看全班时，`questions` 取自考试时的试卷快照，`relatedQuestions` 取自当前题库。两者均提供题型、难度、选项、分值、参考答案和解析（`questionType`、`difficulty`、`optionsJson`、`questionScore`、`answerJson`、`analysis`）。查看个人时，题库关联列表为空，实际考题不提供参考答案和解析。

### 导出分析
GET /api/mastery/export

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，studentId 整数，taskId 整数，chapterId 整数，keyword 字符串，nodeIds 整数[]，type 字符串 默认 nodes |
| 成功响应 | Excel 工作簿二进制流 |

### 样本知识点
```json
{
  "knowledgeNodeId": 8,
  "name": "Python语言特点",
  "chapterId": 800,
  "chapter": "第1章 Python概述与开发环境",
  "stats": {
    "valid": 29,
    "total": 30,
    "noData": 1,
    "questionCount": 2,
    "taskCount": 2,
    "coverage": 96.67,
    "average": 75.86,
    "rate": 75.86,
    "score": 176.0,
    "full": 232.0,
    "fluent": 17,
    "good": 0,
    "basic": 0,
    "weakCount": 12,
    "small": false,
    "weak": false,
    "level": "BASIC"
  }
}
```

## 第十三章  视频学习与热力图
学生端先开启会话。只上报实际播放区间，暂停或跳转要切段。eventKey 用于去重，fromMs、toMs 表示内容坐标。热力图按桶统计覆盖和重复，点击桶用 start 秒定位，零时长不推断完成。

### 创建观看会话
POST /api/video-study/sessions

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | classId * 整数 |
| 请求体 | JSON · asset 字符串、revision 字符串、taskId 整数、studentId 整数 |
| 约束 | 使用资源返回的 asset、revision，任务学习同时传 taskId。 |
| 成功响应 | session、serverTime、position、progress |

### 上报区间
POST /api/video-study/events

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 登录 · 仅本人或授权范围 |
| 查询参数 | classId * 整数 |
| 请求体 | JSON · session 字符串、eventKey 字符串、began 整数、ended 整数、fromMs 整数、toMs 整数、speed 数值、positionMs 整数、close 布尔、studentId 整数 |
| 约束 | session、eventKey、began、ended、fromMs、toMs、speed、positionMs 随实际事件发送。不能上报虚构区间。 |
| 成功响应 | duplicate、closed、position、progress |

### 视频学习概览
GET /api/video-study

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，asset 字符串，taskId 整数，studentId 整数，since 整数，until 整数，chapterId 整数，nodeId 整数 |
| 成功响应 | classId、className、videos、chapters、trend、exams、people、active、assigned、meanCompletion、meanCoverage、meanSeconds、completed、legacyRows、outstanding |

### 时间轴及观看明细
GET /api/video-study/detail

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，asset 字符串，taskId 整数，studentId 整数，since 整数，until 整数，chapterId 整数，nodeId 整数，step 整数，keyword 字符串，status 字符串，page 整数，pageSize 整数，left 整数，right 整数 |
| 成功响应 | video、timeline、rows、total、position、history、step |

### 导出视频统计
GET /api/video-study/export

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，asset 字符串，taskId 整数，studentId 整数，since 整数，until 整数，chapterId 整数，nodeId 整数，step 整数，keyword 字符串，status 字符串，page 整数，pageSize 整数，left 整数，right 整数，type * 字符串，examId 整数，metric 字符串 默认 coverage |
| 成功响应 | Excel 工作簿二进制流 |

## 第十四章  学习行为与成绩关联
仅匹配同一班级、同一考试、考前有效行为及可比成绩。examId 是考试任务编号。metric 默认 coverage，其余可用 completion、seconds、repeated、reviews。按节点或章节分析时应带相应筛选条件。查看 excluded 与 valid 后再解释相关系数。

### 学习行为散点与分组
GET /api/video-study/analysis

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 查询参数 | classId * 整数，asset 字符串，taskId 整数，studentId 整数，since 整数，until 整数，chapterId 整数，nodeId 整数，examId * 整数，metric 字符串 默认 coverage |
| 成功响应 | exam、examId、metric、since、until、total、excluded、points、stats、groups、quadrants |

### 仅返回相关性与分组
GET /api/teacher/insights/classes/{classId}/association

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人管理班级 |
| 路径必填 | classId 整数 |
| 查询参数 | examId * 整数，metric 字符串 默认 coverage |
| 成功响应 | examId、metric、total、valid、excluded、stats、groups |

### 有效样本及相关系数
```json
{
  "metric": "coverage",
  "total": 30,
  "valid": 29,
  "excluded": {
    "缺考或未交": 1
  },
  "stats": {
    "pearson": 0.08413759633026864,
    "spearman": 0.07071578222939873,
    "slope": 0.10465208770235204,
    "intercept": 73.31590132970682,
    "meanX": 31.25,
    "meanY": 76.59,
    "medianCoverage": 29.17,
    "medianScore": 80.0,
    "message": "较弱正相关"
  }
}
```

## 第十五章  智能批改与四维评分
教师通过任务提交列表取得 tid，对报告传提交记录 id，对简答题传考试 attemptId。先读工作区与评分标准，再显式生成，核对证据后暂存或确认。生成和确认均不会自动发布。人工评分不依赖模型可用性。

### 读取评分标准
GET /api/grading/tasks/{tid}/rubric

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | tid 整数 |
| 成功响应 | version、weights、requirements、points，修改前保留版本 |

### 保存评分标准
PUT /api/grading/tasks/{tid}/rubric

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | tid 整数 |
| 请求体 | JSON · enabled 布尔、template 字符串、version 整数、weights 对象、knowledgeNodeIds 对象[]、requirements 字符串、reference 字符串、deductions 字符串、points 对象 |
| 约束 | weights 以 R、L、K、I 为键，总和 100。传现有 version，修改后重新判断建议是否过期。 |
| 成功响应 | 更新后的评分标准与 version |

### 批改工作区
GET /api/grading/tasks/{tid}/items/{id}

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | tid 整数、id 整数 |
| 成功响应 | revision、state、blocks、rubric、suggestion、draft、confirmed、history、rounds。blocks 含 location 和 text |
| 教师对话 | rounds 为同一提交版本的历次建议，按时间升序排列。每项含 suggestionId、teacherNote、teacherReply、score、overallComment。考试的 score 仅为主观题建议分合计。 |

### 单份生成建议
POST /api/grading/tasks/{tid}/items/{id}/generate

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | tid 整数、id 整数 |
| 查询参数 | force 布尔 默认 False |
| 可选请求体 | 作业和考试主观题交互批改传 JSON，含 revision 字符串、teacherNote 字符串（最多 1000 字）和当前 suggestionId 整数（尚无建议时省略）。空请求体或空对象沿用普通批改。 |
| 成功响应 | 建议分 score、suggestionId、证据及反馈。报告返回 dimensions，考试返回 questions |
| 失败处理 | 409 表示版本冲突、已确认、已发布或正在生成。重新读取工作区后再决定是否继续。503 不可用，502 上游异常或结构不合格。保留人工处理入口，禁止把失败写作 0 分。 |

先 GET 工作区取得 revision。首轮 teacherNote 可以为空。每次生成成功后重新 GET 工作区，用 rounds 中与 suggestion.suggestionId 对应的 teacherReply 展示给教师的解释。追问时发送最新 revision、suggestionId 和新点评，设置 force=true。非空点评会触发新评估，空点评且 force=false 时可复用现有建议。

服务端从同一提交中选取最近三轮摘要发给模型，驳回前的对话不再用于复评。teacherNote 和 teacherReply 仅用于教师复核，不随 share 发布。overallComment 是建议评语。生成和采纳都不会写入正式成绩，教师确认后才记录最终分。

考试场景用答卷 attemptId 作为路径中的 id。一键评估发送空字符串 teacherNote。教师可按卷面题号追问，例如“第 2 题已经举例，为什么还扣分？”。工作流用 questionNumber 对照卷面题号，用 questionId 关联逐题建议。每次复评会重新核对整份答卷中的非空主观题。空答在本地按零分处理，客观题沿用原判分。

教师确认考试成绩时回传最新 revision 和 examRevision（答卷的 saveRevision），answers 仅含各主观题的 questionId、score 和 comment。后端将教师确认分与客观题分数合计。暂存考试评分后要更新 saveRevision 并重新读取批改工作区。

### 暂存确认或驳回
POST /api/grading/tasks/{tid}/items/{id}/{action}

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | tid 整数、id 整数、action 字符串 |
| 请求体 | JSON · revision 字符串、suggestionId 整数、dimensions 对象、score 数值、comment 字符串、adjustment 字符串、share 布尔、answers Mark[]、examRevision 整数 |
| 约束 | action 仅 draft、confirmed、rejected。回传 revision。公开标记 share 需人工核对，改变建议分时填写调整原因。 |
| 成功响应 | 按操作写入复核事件。重新读取工作区获取新 revision |

### 任务批改统计
GET /api/grading/tasks/{tid}/stats

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | tid 整数 |
| 成功响应 | submitted、confirmed、averages 和 items 明细 |

### 简答题评分建议
POST /api/exam-attempts/{attemptId}/ai-grade

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | attemptId 整数 |
| 成功响应 | questions[].questionId、gradingPoints、score、analysis、comment |

### 作业建议
POST /api/submissions/{submissionId}/ai-grade

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人或授权范围 |
| 路径必填 | submissionId 整数 |
| 成功响应 | 报告建议分与评分维度。旧协议取决于服务配置 |

### 四维建议与人工调整
R 内容相关性 90×30%，L 逻辑结构 80×25%，K 知识点覆盖 85×30%，I 创新性 70×15%。建议百分制得分为 83，在 50 分制下为 41.5。教师将 R 改为 95 后，得分变为 42.25。以下为提交复核的字段样例，版本与建议 ID 必须使用本次读取值。
```json
{
  "revision": "<CURRENT_REVISION>",
  "suggestionId": 28,
  "dimensions": {
    "R": 95,
    "L": 80,
    "K": 85,
    "I": 70
  },
  "score": 42.25,
  "comment": "补充异常值处理前后的统计对照。",
  "adjustment": "依据清洗步骤补充内容相关性得分。",
  "share": true
}
```

## 第十六章  学生反馈与个人报告
学生用自己的票据查询本人，只有已发布且教师同意公开的反馈才显示评分细节。前端应区分未发布、没有公开维度以及未提交。资源仍需通过班级权限检查。

### 学生读取已发布反馈
GET /api/grading/tasks/{tid}/feedback

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 路径必填 | tid 整数 |
| 成功响应 | score、totalScore、publishedAt、comment、dimensions 或 points、resources。未发布拒绝 |

### 个人学习报告
GET /api/student/report

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 查询参数 | classId 整数 |
| 成功响应 | totalTasks、completedTasks、completionRate、studySeconds、stageScore、finalScore、gradedCount |

### 学习任务状态
GET /api/student/tasks

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 学生 · 仅本人或授权范围 |
| 查询参数 | classId 整数 |
| 成功响应 | 本人任务及 studentStatus |

### 已发布反馈摘录
```json
{
  "taskId": 71244,
  "published": true,
  "score": 42.25,
  "totalScore": 50.0,
  "percent": 84.5,
  "publishedAt": "2026-12-28T03:09:23.311385",
  "dimensions": [
    {
      "dimensionName": "内容相关性",
      "score": 95,
      "weight": 30,
      "reason": "围绕缺失与重复处理给出了步骤",
      "improvement": "补充数据范围说明",
      "strengths": "围绕缺失与重复处理给出了步骤",
      "issues": "缺少指标定义"
    }
  ]
}
```

## 第十七章  子项目二数据对接
本组接口均只读。授权教师先查询 classes，再以 classId 查询概览，从 knowledge 取得节点分布，必要时以学生编号查询发布明细。视频和行为相关性接口不含个人明细。可执行的 PowerShell 示例见独立对接说明。

### 班级概览及各章节与节点指标
GET /api/teacher/insights/classes/{classId}

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人管理班级 |
| 路径必填 | classId 整数 |
| 成功响应 | classId、className、courseId、semester、grades、trend、knowledge、chapters、omitted、unlinked |

### 在班学生成绩和知识点
GET /api/teacher/insights/classes/{classId}/students/{studentId}

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人管理班级 |
| 路径必填 | classId 整数、studentId 整数 |
| 成功响应 | classId、studentId、stageScore、finalScore、published、knowledge |

### 视频覆盖与完成人数
GET /api/teacher/insights/classes/{classId}/videos

| 项目 | 说明（查询参数 * 为必填，其余按业务条件传递） |
| --- | --- |
| 权限 | 教师 · 仅本人管理班级 |
| 路径必填 | classId 整数 |
| 成功响应 | Video[] 列表，逐项字段见 OpenAPI |

### 对接步骤
登录 → 读取 classes 的 records → 获取班级概览 → 用 knowledgeNodeId 连接个人 knowledge 字典 → 查询 videos → 按 examId 查询 association。成绩的 published 数组仅包含已发布记录。对接无需获取原始文件。
```json
{
  "asset": "RESOURCE:70001",
  "title": "函数定义与返回值",
  "threshold": 90,
  "stats": {
    "expected": 30,
    "started": 24,
    "completed": 13,
    "learning": 11,
    "untouched": 6,
    "completion": 43.33,
    "average": 59.87,
    "meanSeconds": 59.56
  }
}
```

```json
{
  "taskId": 71241,
  "taskType": "EXAM",
  "score": 8.0,
  "totalScore": 10.0,
  "percent": 80.0,
  "status": "PUBLISHED",
  "publishedAt": "2026-12-28T02:44:46.202448",
  "correctedAt": null
}
```

## 第十八章  典型调用示例
以下为联调数据摘录与请求模板。登录以后在请求头中传递票据。例中班级、任务、题目和资源来自不同场景，不应原样批量回放。对接演示库时使用实际查询结果替换各编号和版本。

### 新题及规则组卷
GET /api/questions?questionType=SHORT&difficulty=MEDIUM&knowledgeNodeIds=46 可筛选已关联题目。POST /api/questions 可提交下列请求，创建后读取 id。GET /api/questions/{questionId} 复核，修改用 PUT，停用或删除前检查是否被引用。

```json
{"catalogNodeId":804,"questionType":"SHORT","stem":"解释函数默认参数的求值时机。",
"answer":"定义时求值。","analysis":"说明共享可变对象。","difficulty":"MEDIUM",
"score":5,"knowledgeNodeIds":[46],"createdBy":41001}
```

规则组卷见第八章。以下是 POST /api/papers 的手动组卷例，随后对返回的 id 调用发布接口。

```json
{"paperTitle":"函数练习","durationMinutes":30,"generateType":"MANUAL",
"status":"READY","totalScore":10,"questions":[{"id":308,"questionScore":5},
{"id":312,"questionScore":5}]}
```

### 发布与交卷
POST /api/papers/{paperId}/publish 的请求体示例。返回的任务编号可用于学生的 start 与 submit，示例时间应换成当前授课时段。

```json
{"requestId":"course-publish-demo-01","revision":1,"taskTitle":"函数练习",
"durationMinutes":30,"counted":false,"targets":[{"classId":700,
"startAt":"2027-04-05T09:00:00","deadlineAt":"2027-04-05T10:00:00"}]}
```

POST /api/student/exams/{taskId}/start 以空对象开始。获取 data.attemptId、revision 与 questions。提交时只传自己的答案，不提交自评得分或标准答案。

```json
{"attemptId":1484,"revision":1,"answers":[
{"questionId":308,"answer":"B","marked":false},
{"questionId":312,"answer":"计算并返回均值","marked":false}]}
```

### 报告提交和复核
POST /api/files/upload 后，用返回值调用 POST /api/tasks/{taskId}/submissions。教师用 GET /api/grading/tasks/{tid}/items/{id} 核对原文。取得明确的模型调用授权后才可 POST 同路径下的 /generate。批处理先 /batch/preview 再 /batch/start，GET /batch 查状态，/batch/cancel 仅请求停止后续处理。

```json
{"submitText":"订单清洗实验","submitFileName":"实验报告.pdf",
"submitFileUrl":"<UPLOAD_RESPONSE_FILE_URL>"}
```

先 POST 复核路径的 /draft 保存教师意见，随后 /confirmed 确认，或 /rejected 记录驳回。发布预检使用 GET /api/teacher/grades/publication?taskIds=71244。确需免考时 POST 同路径，示例为 {"taskIds":[71244],"missingPolicy":"EXEMPT"}。发布后学生 GET /api/grading/tasks/71244/feedback，未发布时业务码 409。

### 成绩、掌握度与播放事件
GET /api/gradebook?classId=700&page=1&pageSize=20 返回 students 和 stats，GET /api/mastery/heatmap?classId=700&page=1 的 rows 与 nodeIds 对应。GET /api/video-study/detail?classId=700&asset=RESOURCE%3A70001 返回 timeline。播放事件必须来自播放器，下例只演示字段。

```json
{"session":"<SESSION>","eventKey":"<EVENT_ID>","began":1800000000000,
"ended":1800000005000,"fromMs":4000,"toMs":9000,"speed":1,
"positionMs":9000,"close":false}
```

## 附录 A  指标与数据字典
| 指标 | 字段 | 口径与边界 |
|---|---|---|
| 原始分 | score、totalScore | 实得分与满分，单位为分，满分大于零。真实零分参与统计。缺失不是零 |
| 百分制 | percent | 原始分除以满分乘 100。无有效满分时为空 |
| 加权 | components、contribution | 同类有效实得合计除以该类满分合计，再乘该类权重。免考剔除，缺交按教师发布策略处理 |
| 阶段与最终 | stageScore、finalScore | 有效贡献合计按有效权重归一至 100。全部必计条件满足才给最终分。显示到两位小数 |
| 班级统计 | count、average、median | 有成绩学生为分母。按阶段成绩求均值和中位数。无有效记录不推算 |
| 成绩分段 | distribution | 60、70、80、90 为分界，左闭右开，最高段含 100。及格从 60 起，优秀从 90 起 |
| 发布状态 | published、publishedAt | 任务开放、教师确认、成绩发布是不同状态。更正时间 correctedAt 可空 |
| 个人掌握度 | mastery | 同一节点有效证据得分合计除以对应满分合计乘 100。4/5 与 6/15 合并为 50%，不能平均两道题百分比 |
| 班级掌握度 | average、rate | average 按有效学生的个人掌握度等权平均。rate 为总得分除以总满分的百分比。无考核学生排除 |
| 章节掌握度 | chapters | 按章节范围汇总有效证据。同一题的多节点关联不得按节点重复叠加得分 |
| 有效考核 | valid、noData | 有证据学生数与无数据人数。coverage 为有效人数占应统计人数的百分比 |
| 有效时长 | seconds、meanSeconds | 有效播放的真实时间区间合并后计秒，班级值取应学范围的平均数。不同于播放内容秒数 |
| 去重覆盖 | covered、percent | 视频坐标区间并集长度，单位秒。除以视频长度乘 100 得覆盖率。重复播放不扩大已覆盖部分 |
| 视频完成率 | completion、average | 完成人数除以应学人数乘 100。average 为平均覆盖比例，不能用进度条当前位置代替 |
| Pearson | stats.pearson | 有效配对的离均差乘积之和除以两列离均差平方和乘积的平方根。范围 -1 至 1，样本不足 10 或零方差不解释相关性 |
| 四维评分 | dimensions、weight | 各维度 0 至 100，权重合计 100。总分等于维度分乘权重之和乘满分再除以 10000 |
| 建议与确认 | suggestedScore、score | 建议分供复核。正式确认分来自教师，不能把生成完成视为发布。简答题按分点评分并保留依据 |

## 附录 B  状态枚举
| 对象 | 值 | 含义 |
|---|---|---|
| 试题 | SINGLE、MULTIPLE、JUDGE、FILL、SHORT、CODING | 单选、多选、判断、填空、简答及编程。按真实候选集可用性组卷 |
| 难度 | EASY、MEDIUM、HARD | 简单、中等、困难 |
| 试卷 | DRAFT、READY | 编辑中、可发布 |
| 学生任务 | UPCOMING、TODO、IN_PROGRESS、SUBMITTED、GRADED、OVERDUE | 未开始、待做、进行中、已交、已评分、过期 |
| 缺交处理 | ZERO、EXEMPT | 记零分、免考 |
| 掌握等级 | FLUENT、GOOD、BASIC | 分别从 90、80、60 起。低于 60 需加强，没有证据单列 |
| 复核路径 | draft、confirmed、rejected | 暂存、确认、驳回，均不直接发布 |
| 导出范围 | videos、chapters、students、timeline、analysis | 视频统计导出必传 type，后几类需提供对应资源或考试范围 |

## 附录 C  错误码与处理
| 状态或业务码 | 含义 | 客户端动作 |
|---|---|---|
| 400 | 缺少参数、值超范围或格式不符 | 检查字段、文件和业务规则 |
| 401、403 | 身份失效或权限不足 | 重新认证或核对所属班级。禁止尝试其他人的凭证 |
| 404 | 对象不存在或范围不可见 | 刷新列表，使用当前范围返回的标识 |
| 409 | 版本冲突、状态不满足或反馈未发布 | 重新读取状态，不自动覆盖 |
| 429 | 超过调用限额 | 停止生成，稍后再评估或改人工处理 |
| 500 | 服务内部异常 | 记录请求时间与路径，脱敏后排查 |
| 501 | 未启用的通用旧接口 | /api/ai/review、/api/ai/recommendations、/api/ai/knowledge-extract 不可用于本版对接 |
| 502、503 | 上游响应失败、格式不合规或生成服务关闭 | 保留原作答，允许人工处理。不能把失败当作分数 |

## 附录 D  HTTP 操作索引
以下逐项列出方法、完整路径、入口身份及请求参数。登录表示仍须通过服务层的资源、本人或角色检查。Q 为查询名，星号代表必填。B 为请求体，详细类型及嵌套字段见同版本 openapi.json。操作按路径排序。未启用路由标明 501。

| 方法 | 请求路径 | 入口 | 查询 / 请求体 |
| --- | --- | --- | --- |
| POST | /api/ai/chat | 登录 |  B JSON |
| POST | /api/ai/chat/stream | 登录 |  B JSON |
| POST | /api/ai/course-catalog-draft | 教师 | Q courseId* B JSON |
| POST | /api/ai/knowledge-extract | 501 |  B KnowledgeExtractRequest |
| POST | /api/ai/knowledge-graph-draft | 教师 |  B KnowledgeGraphDraftRequest |
| POST | /api/ai/recommendations | 501 |  B RecommendationRequest |
| GET | /api/ai/results/{resultId} | 登录 | — |
| POST | /api/ai/review | 501 |  B AiReviewRequest |
| POST | /api/auth/login | 公开 |  B LoginRequest |
| POST | /api/auth/logout | 登录 | — |
| GET | /api/auth/me | 登录 | — |
| POST | /api/auth/register | 公开 |  B RegisterRequest |
| POST | /api/auth/reset-password | 公开 |  B ResetPasswordRequest |
| PUT | /api/auth/users/me | 登录 |  B UpdateProfileRequest |
| PUT | /api/auth/users/me/password | 登录 |  B ChangePasswordRequest |
| POST | /api/auth/verification-code | 公开 |  B SendVerificationCodeRequest |
| GET | /api/classes | 教师 | Q page pageSize |
| POST | /api/classes | 教师 |  B CreateClassRequest |
| GET | /api/classes/imported | 教师 | — |
| POST | /api/classes/join | 学生 |  B JoinClassRequest |
| GET | /api/classes/student | 学生 | — |
| GET | /api/classes/{classId} | 登录 | — |
| PUT | /api/classes/{classId} | 教师 |  B UpdateClassRequest |
| DELETE | /api/classes/{classId} | 教师 | — |
| PUT | /api/classes/{classId}/archive | 教师 | — |
| POST | /api/classes/{classId}/foundation-classes/{foundationClassId}/students | 教师 | — |
| GET | /api/classes/{classId}/students | 登录 | Q page pageSize |
| POST | /api/classes/{classId}/students | 教师 |  B AddClassStudentRequest |
| DELETE | /api/classes/{classId}/students/{studentId} | 教师 | — |
| GET | /api/course | 登录 | — |
| PUT | /api/course | 教师 |  B Details |
| PUT | /api/course/chapters | 教师 |  B Catalog |
| GET | /api/exam-attempts/{attemptId}/ai-grade | 教师 | — |
| POST | /api/exam-attempts/{attemptId}/ai-grade | 教师 | — |
| PUT | /api/exam-attempts/{attemptId}/grade | 教师 |  B Grade |
| POST | /api/exam-papers/generate | 教师 |  B GeneratePaperRequest |
| POST | /api/exam-papers/{paperId}/attempts | 学生 |  B SubmitExamRequest |
| POST | /api/files/upload | 登录 |  B 文件 |
| GET | /api/foundation/classes | 教师 | Q keyword |
| GET | /api/foundation/classes/{classId}/students | 教师 | — |
| GET | /api/foundation/options | 公开 | — |
| GET | /api/foundation/students | 教师 | Q keyword college major className |
| GET | /api/gradebook | 登录 | Q classId* keyword taskType taskId status minScore maxScore studentId page pageSize sort |
| GET | /api/gradebook/export | 教师 | Q classId* keyword taskType taskId status minScore maxScore studentId page pageSize sort |
| GET | /api/gradebook/record | 登录 | Q classId* taskId* studentId |
| PUT | /api/gradebook/weights | 教师 | Q classId* B Settings |
| GET | /api/grades | 登录 | Q classId* studentId* page pageSize |
| GET | /api/grades/export | 登录 | Q classId* studentId* |
| GET | /api/grades/student-recommendations | 登录 | Q classId* studentId* |
| POST | /api/grades/student-recommendations | 登录 |  B JSON |
| GET | /api/grades/summary | 登录 | Q classId* |
| GET | /api/grading/tasks/{tid}/batch | 教师 | — |
| POST | /api/grading/tasks/{tid}/batch/cancel | 教师 | — |
| POST | /api/grading/tasks/{tid}/batch/preview | 教师 |  B Selection |
| POST | /api/grading/tasks/{tid}/batch/start | 教师 |  B Selection |
| GET | /api/grading/tasks/{tid}/export | 教师 | — |
| GET | /api/grading/tasks/{tid}/feedback | 学生 | — |
| GET | /api/grading/tasks/{tid}/items/{id} | 教师 | — |
| POST | /api/grading/tasks/{tid}/items/{id}/generate | 教师 | Q force、可选 B Generation |
| GET | /api/grading/tasks/{tid}/items/{id}/history/{event} | 教师 | — |
| POST | /api/grading/tasks/{tid}/items/{id}/{action} | 教师 |  B Review |
| GET | /api/grading/tasks/{tid}/rubric | 教师 | — |
| PUT | /api/grading/tasks/{tid}/rubric | 教师 |  B JSON |
| GET | /api/grading/tasks/{tid}/stats | 教师 | — |
| GET | /api/grading/templates | 教师 | — |
| GET | /api/knowledge/courses | 登录 | — |
| POST | /api/knowledge/drafts | 教师 |  B DraftInput |
| POST | /api/knowledge/edges | 教师 |  B CreateKnowledgeEdgeRequest |
| PUT | /api/knowledge/edges/{edgeId} | 教师 |  B UpdateKnowledgeEdgeRequest |
| DELETE | /api/knowledge/edges/{edgeId} | 教师 | — |
| GET | /api/knowledge/graph | 登录 | Q courseId |
| POST | /api/knowledge/initialize | 教师 | — |
| GET | /api/knowledge/nodes | 登录 | Q catalogNodeId keyword status difficulty |
| POST | /api/knowledge/nodes | 教师 |  B Form |
| GET | /api/knowledge/nodes/{nodeId} | 登录 | — |
| PUT | /api/knowledge/nodes/{nodeId} | 教师 |  B Form |
| DELETE | /api/knowledge/nodes/{nodeId} | 教师 | — |
| GET | /api/knowledge/nodes/{nodeId}/associations | 登录 | — |
| PUT | /api/knowledge/nodes/{nodeId}/chapter | 教师 |  B ChapterLink |
| GET | /api/mastery | 登录 | Q classId* studentId taskId |
| GET | /api/mastery/export | 登录 | Q classId* studentId taskId chapterId keyword nodeIds type |
| GET | /api/mastery/heatmap | 登录 | Q classId* taskId chapterId keyword page pageSize |
| GET | /api/mastery/nodes/{nodeId} | 登录 | Q classId* studentId taskId |
| GET | /api/messages | 登录 | — |
| POST | /api/messages | 登录 |  B SendMessageRequest |
| GET | /api/messages/conversation/{userId} | 登录 | — |
| DELETE | /api/messages/conversation/{userId} | 登录 | — |
| PUT | /api/messages/conversation/{userId}/read-all | 登录 | — |
| PUT | /api/messages/{messageId}/read | 登录 | — |
| GET | /api/notifications | 登录 | — |
| POST | /api/notifications | 登录 |  B CreateNotificationRequest |
| PUT | /api/notifications/read-all | 登录 | — |
| GET | /api/notifications/unread-count | 登录 | — |
| PUT | /api/notifications/{notificationId}/read | 登录 | — |
| GET | /api/papers | 教师 | Q classId knowledgeNodeIds |
| POST | /api/papers | 教师 |  B JSON |
| POST | /api/papers/ai-confirm | 教师 |  B Confirmation |
| POST | /api/papers/ai-preview | 教师 |  B JSON |
| POST | /api/papers/ai-revise | 教师 |  B Revision |
| GET | /api/papers/ai-weaknesses | 教师 | Q classId* |
| POST | /api/papers/generation | 教师 |  B JSON |
| PUT | /api/papers/{id} | 教师 |  B JSON |
| DELETE | /api/papers/{id} | 教师 | — |
| POST | /api/papers/{id}/copy | 教师 | — |
| GET | /api/papers/{id}/coverage | 教师 | — |
| GET | /api/papers/{paperId}/publications | 教师 | — |
| POST | /api/papers/{paperId}/publish | 教师 |  B Publish |
| GET | /api/qa/meetings/student | 学生 | — |
| GET | /api/qa/meetings/teacher | 教师 | — |
| GET | /api/qa/meetings/{meetingId} | 登录 | — |
| DELETE | /api/qa/meetings/{meetingId} | 登录 | — |
| PUT | /api/qa/meetings/{meetingId}/end | 登录 | — |
| PUT | /api/qa/meetings/{meetingId}/start | 登录 | — |
| POST | /api/qa/questions | 登录 |  B CreateQaQuestionRequest |
| GET | /api/qa/questions/student | 学生 | — |
| GET | /api/qa/questions/teacher | 教师 | Q status |
| GET | /api/qa/questions/{questionId} | 登录 | — |
| POST | /api/qa/questions/{questionId}/meetings | 登录 |  B CreateQaMeetingRequest |
| POST | /api/qa/questions/{questionId}/messages | 登录 |  B CreateQaMessageRequest |
| PUT | /api/qa/questions/{questionId}/status | 登录 |  B UpdateQaStatusRequest |
| GET | /api/questions | 教师 | Q page pageSize classId questionType difficulty keyword catalogNodeId knowledgeNodeIds match unlinked |
| POST | /api/questions | 教师 |  B CreateQuestionRequest |
| PUT | /api/questions/batch | 教师 |  B Batch |
| POST | /api/questions/export | 教师 |  B ExportRequest |
| POST | /api/questions/import | 教师 | Q confirm B 文件 |
| POST | /api/questions/initialize | 教师 | — |
| PUT | /api/questions/knowledge/batch | 教师 |  B SupplementRequest |
| GET | /api/questions/template | 教师 | — |
| POST | /api/questions/{id}/copy | 教师 | — |
| GET | /api/questions/{questionId} | 教师 | — |
| PUT | /api/questions/{questionId} | 教师 |  B UpdateQuestionRequest |
| DELETE | /api/questions/{questionId} | 教师 | — |
| GET | /api/resources | 登录 | Q classId resourceType keyword page pageSize knowledgeNodeIds |
| POST | /api/resources | 教师 | Q classId* catalogNodeId uploaderId* resourceTitle* resourceType* durationSeconds knowledgeNodeIds downloadEnabled B 文件 |
| POST | /api/resources/upload | 教师 | Q classId* catalogNodeId uploaderId resourceTitle* resourceType* durationSeconds downloadEnabled knowledgeNodeIds B 文件 |
| GET | /api/resources/{resourceId} | 登录 | — |
| PUT | /api/resources/{resourceId} | 教师 |  B UpdateResourceRequest |
| DELETE | /api/resources/{resourceId} | 教师 | — |
| GET | /api/resources/{resourceId}/preview | 登录 | — |
| GET | /api/resources/{resourceId}/tracking | 登录 | — |
| GET | /api/student/contacts | 学生 | Q classId |
| GET | /api/student/continue-learning | 学生 | Q classId |
| GET | /api/student/courses | 学生 | — |
| GET | /api/student/courses/{classId}/outline | 学生 | — |
| GET | /api/student/courses/{classId}/resources/{resourceId} | 学生 | — |
| PUT | /api/student/exams/{taskId}/answers | 学生 |  B Save |
| POST | /api/student/exams/{taskId}/start | 学生 | — |
| POST | /api/student/exams/{taskId}/submit | 学生 |  B Save |
| GET | /api/student/reminders | 学生 | Q classId |
| GET | /api/student/report | 学生 | Q classId |
| GET | /api/student/tasks | 学生 | Q classId |
| GET | /api/student/weekly-overview | 学生 | Q classId |
| GET | /api/submissions/{submissionId}/ai-grade | 教师 | — |
| POST | /api/submissions/{submissionId}/ai-grade | 教师 | — |
| PUT | /api/submissions/{submissionId}/grade | 教师 |  B GradeSubmissionRequest |
| GET | /api/tasks | 登录 | Q classId taskType status keyword page pageSize knowledgeNodeIds |
| POST | /api/tasks | 教师 |  B CreateTaskRequest |
| GET | /api/tasks/{taskId} | 登录 | — |
| PUT | /api/tasks/{taskId} | 教师 |  B UpdateTaskRequest |
| DELETE | /api/tasks/{taskId} | 教师 | — |
| GET | /api/tasks/{taskId}/exam-attempts | 登录 | — |
| GET | /api/tasks/{taskId}/exam-paper | 登录 | — |
| POST | /api/tasks/{taskId}/missing-grade | 教师 |  B JSON |
| POST | /api/tasks/{taskId}/publish-grades | 教师 | — |
| GET | /api/tasks/{taskId}/submissions | 教师 | — |
| POST | /api/tasks/{taskId}/submissions | 学生 |  B SubmitTaskRequest |
| GET | /api/teacher/dashboard/overview | 教师 | Q classId semester |
| GET | /api/teacher/grades/class-analysis | 教师 | Q classIds |
| GET | /api/teacher/grades/class-stats | 教师 | — |
| GET | /api/teacher/grades/course-settings | 教师 | Q classId* |
| PUT | /api/teacher/grades/course-settings | 教师 | Q classId* B JSON |
| GET | /api/teacher/grades/course-stats | 教师 | — |
| GET | /api/teacher/grades/export | 教师 | Q semester classId studentId |
| GET | /api/teacher/grades/publication | 教师 | Q taskIds* |
| POST | /api/teacher/grades/publication | 教师 |  B Request |
| GET | /api/teacher/grades/review | 教师 | Q taskId* studentId* |
| POST | /api/teacher/grades/review | 教师 |  B Change |
| GET | /api/teacher/grades/student-recommendations | 教师 | Q classId* studentId* |
| POST | /api/teacher/grades/student-recommendations | 教师 |  B JSON |
| GET | /api/teacher/grades/student-stats | 教师 | Q classId |
| GET | /api/teacher/insights/classes/{classId} | 教师 | — |
| GET | /api/teacher/insights/classes/{classId}/association | 教师 | Q examId* metric |
| GET | /api/teacher/insights/classes/{classId}/students/{studentId} | 教师 | — |
| GET | /api/teacher/insights/classes/{classId}/videos | 教师 | — |
| GET | /api/teacher/students | 教师 | Q page pageSize keyword classId major |
| POST | /api/teacher/students | 教师 |  B CreateTeacherStudentRequest |
| GET | /api/teacher/students/export | 教师 | Q keyword classId major |
| POST | /api/teacher/students/import | 教师 |  B 文件 |
| GET | /api/teacher/students/import-template | 教师 | — |
| GET | /api/teacher/students/search-all | 教师 | Q keyword |
| GET | /api/teacher/students/{studentId} | 教师 | — |
| PUT | /api/teacher/students/{studentId} | 教师 |  B UpdateTeacherStudentRequest |
| DELETE | /api/teacher/students/{studentId} | 教师 | — |
| POST | /api/video-logs | 学生 |  B CreateVideoLogRequest |
| GET | /api/video-study | 教师 | Q classId* asset taskId studentId since until chapterId nodeId |
| GET | /api/video-study/analysis | 教师 | Q classId* asset taskId studentId since until chapterId nodeId examId* metric |
| GET | /api/video-study/detail | 教师 | Q classId* asset taskId studentId since until chapterId nodeId step keyword status page pageSize left right |
| POST | /api/video-study/events | 登录 | Q classId* B Report |
| GET | /api/video-study/export | 教师 | Q classId* asset taskId studentId since until chapterId nodeId step keyword status page pageSize left right type* examId metric |
| PUT | /api/video-study/markers | 教师 | Q classId* B MarkRequest |
| POST | /api/video-study/sessions | 登录 | Q classId* B Open |
| GET | /api/videos | 登录 | Q classId knowledgeNodeIds |
| POST | /api/videos/upload | 教师 | Q classId* uploaderId title* description chapterTitle durationSeconds sortOrder knowledgeNodeIds B 文件 |
| GET | /api/videos/{videoId} | 登录 | — |
| PUT | /api/videos/{videoId} | 教师 |  B JSON |
| DELETE | /api/videos/{videoId} | 教师 | — |
| POST | /api/videos/{videoId}/logs | 学生 |  B JSON |
| GET | /api/videos/{videoId}/progress | 登录 | — |
