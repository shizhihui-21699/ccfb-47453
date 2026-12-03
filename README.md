# 大件吊装方案助手（Java）

> 技术员口述设备重量、外形尺寸、就位位置和场地情况；本地替身模型把口述结构化为需求，
> 通过**工具调用**查询吊车起重性能表、完成负荷率 / 吊索夹角 / 支腿地基承载力 / 场地障碍校核，
> 单机不够时自动推荐**双机抬吊**并给出同步与整改措施，方案提交**技术负责人审批**后归档。
> 全流程离线运行（JDK 17+，零第三方依赖），适配工地不稳定网络；远程大模型留有标准接缝，
> 不可用时自动回退本地替身。

## 一、题目难点与实现对照

| 题目中的难点 | 本项目的实现 | 关键代码 |
|---|---|---|
| 每台吊车在不同臂长、作业半径下额定起重量不同 | `data/cranes.json` 内置 4 台吊车、16 张臂长性能表；`LoadChartService` 按表点**线性插值**查额定值，并结合臂架几何（臂长²=半径²+竖直 reach²）筛选能达到就位高度的最短臂长工况 | `engine/LoadChartService.java`、`domain/BoomChart.java`、`data/DataLoader.java` |
| 站位受场地和障碍限制 | 站位/吊点平面坐标 + 障碍物（配电箱、管廊）；`SiteConstraintChecker` 计算障碍到臂架投影段的水平距离、走廊侵入与臂架高度处的**垂直净空**，并检查站位与障碍距离 | `engine/SiteConstraintChecker.java` |
| 单机不够时双机抬吊，每台负荷率上限更严 | 枚举 4 吊车 × 4 吊车 = 16 个双机组合 + 单机 站位×吊车 组合；单机默认负荷率上限 **90%**，双机执行更严的 **80%**（GB 6067.1 口径，`Policy.TANDEM_LOAD_RATIO_LIMIT`）；按重心与两吊点杠杆关系自动分配 45%/55% 载荷 | `engine/PlanRecommender.java` |
| 两车要同步 | 双机方案自带 6 条同步管控要求（吊钩高差 ±50mm、统一指挥、试吊、沉降观测、风限等），写入方案书与 Web 面板 | `domain/Policy.java#TANDEM_SYNC_REQUIREMENTS`、`report/ReportRenderer.java` |
| 吊索夹角越大单肢受力越大 | 公式 `T = W / (n·cos(α/2))`；支持夹角直接给、或由索长/吊点间距/吊点矩形几何反算；按建议 ≤60°、硬限 90° 判定，并自动设计夹角与索具 WLL 选型 | `engine/SlingCalculator.java` |
| 支腿下地基承载力要核 | 四支腿刚性平台反力模型：`Rmax = (G+φQ)/4 + φQ·R/(4·hx)`；`p = Rmax/(垫板长×宽) ≤ fak`；不满足时按所需面积从垫板/路基箱目录选型并复核 | `engine/GroundBearingCalculator.java` |
| 方案要技术负责人确认 | 状态机 `DRAFT → SUBMITTED → APPROVED/REJECTED`，守卫非法跳转，记录操作人/角色/意见/时间，JSON 落盘 + 导出 Markdown 方案书；CLI 与 Web 均可审批 | `plan/PlanService.java`、`plan/PlanRepository.java`、`web/AssistantHttpServer.java` |
| 工地网络不稳，模型先用本地替身 | 默认 `StubModelBrain`：确定性中文口述解析 + 与真实 LLM 同构的 tool-calling 循环（6~8 次工具调用，完整轨迹可看）；数据全部本地；`RemoteLlmBrain` 为 OpenAI 兼容适配器（5s/8s 超时），失败自动回退替身 | `agent/`、`agent/remote/`、`bootstrap/AppContext.java` |

## 二、快速开始（macOS / Linux，JDK 17+）

```bash
# 1) 构建 + 运行 117 项断言测试 + 打可执行 jar（零依赖，约 10 秒）
./build.sh

# 2) 一键端到端演示：两个场景（单机 46t / 双机 118t），含工具轨迹、全部校核、审批
./demo.sh
# 或分步：
./run.sh demo all          # 两个场景
./run.sh demo single       # 仅单机
./run.sh demo tandem       # 仅双机（重点展示夹角/地基整改与 80% 上限）

# 3) 启动 Web 控制台（浏览器打开 http://127.0.0.1:8080）
./run.sh serve
#   页面上可点“示例一/示例二”、粘贴口述、查看工具时间线与校核卡片、执行审批

# 4) 交互式口述 / 单条解析 / 直接跑结构化请求
./run.sh chat                                   # REPL，逐句口述
./run.sh chat --text "设备重46吨，长7.2米……"
./run.sh parse "设备重80吨，长10米……"           # 只看结构化 JSON
./run.sh recommend --file data/scenarios/tandem-request.json --save

# 5) 方案库与审批
./run.sh plans list
./run.sh show PLAN-xxxx
./run.sh submit PLAN-xxxx --by 王磊(技术员)
./run.sh approve PLAN-xxxx --by 李建国(技术负责人) --comment "同意"
./run.sh reject  PLAN-xxxx --by 李建国(技术负责人) --comment "补充地基处理"
```

> 本机若默认 `java` 是 macOS 占位程序，`build.sh`/`run.sh` 会自动探测
> `/opt/homebrew/opt/openjdk@17`、`openjdk@21` 等 Homebrew JDK；也可自行 `export JAVA_HOME=/path/to/jdk17`。

Gradle 同样可用（已验证 Gradle 9.9 + JDK 17）：

```bash
gradle testAll          # 编译并运行自带测试套件（不依赖 JUnit）
gradle run --args="demo all"
```

## 三、两个内置演示场景的预期结果

`./demo.sh` 使用 `data/dictation/single.txt` 与 `tandem.txt` 两段口述，脚本化完成
“解析 → 性能查询 → 推荐 → 三项复核 → 生成方案 → 提交 → 技术负责人批准”。

**场景一：循环水泵换热器 46t（单机）**

- 口述解析：46t、7.2×3.0×3.6m、就位标高 12m、C30 地面 200kPa、站位 (0,0)→就位点 (10,0)、配电箱 (6,-3) 高 4m、4 肢索长 6m（吊点矩形 5.6×2.0）WLL 20t。
- 推荐：**XCA220（220t 全地面）臂长 30m / 半径 10m**，性能表额定 63t，计算载荷 48t，负荷率 **76.2% ≤ 90%**。
- 吊索几何反算夹角 59.4°（≤60°），单肢 135.5kN ≈ 13.82t，利用率 69%。
- 地基：最不利支腿反力 594kN，2.5×2.5m 垫板下压力 95kPa ≤ 200kPa。
- 障碍：配电箱距臂架中心线水平 3.0m（走廊半宽 2.0m），该处臂高约 19.2m，无干涉。

**场景二：加氢反应器 118t（双机抬吊，含整改闭环）**

- 口述解析：118t、14×4.6×5.2m、重心偏 B 侧 0.6m、就位标高 15m、回填土 90kPa、管廊 (0,7.5) 高 9m；
  A 腿 站位 (-13,0)/吊点 (-6,0)/半径 7m，B 腿 站位 (14,0)/吊点 (6,0)/半径 8m；初拟夹角 100°、2 肢、WLL 30t、2.0×2.0m 垫板。
- 引擎先按原始参数初核：**吊索夹角 100° 超 90° 硬限、单肢等效 43.3/52.4t 远超 30t；两侧接地压力 142/178kPa 远超 90kPa**（as-is 候选普遍不合格）。
- 工程化设计后推荐：**A 侧 XCA220（臂 30/R7，额定 97t，载荷 55.6t=45%，负荷率 57.3%）+
  B 侧 XCA300（臂 32/R8，额定 110t，载荷 67.4t=55%，负荷率 61.3%）**，双双 ≤ **80%**。
  - 对照：XCA220+XCA220 组合 B 侧负荷率 82.2%，被 80% 严限淘汰（测试固化）。
  - 措施：夹角降到 ≤60°（单肢受力降约 26%）、索具升级为 50t/肢（整改后利用率 64%/78%）、
    两侧垫板改用 3.0×3.0m（设计压力 63/79kPa ≤ 90kPa）。
  - 管廊水平净距 9.6m，不侵入走廊；同步要求 6 条随方案输出。
- 方案经技术负责人“李建国”批准，Markdown 方案书与 JSON 归档于 `lifting-data/`。

## 四、架构与代码结构

```
src/main/java/com/lifting/
├── json/Json.java                 # 零依赖 JSON 解析/序列化
├── domain/                        # 领域模型与策略阈值
│   ├── LiftRequest/Equipment/SiteInfo/Obstacle/SlingSpec/Stand/TandemLeg
│   ├── Crane/BoomChart/RadiusCapacity/EquipmentCatalog/Sling/Pad
│   ├── CraneSelection/PlanOption/Recommendation/Check/CheckStatus
│   ├── LiftPlan/PlanStatus/ApprovalEvent
│   ├── Policy.java                # 90%/80%、角度 60/90、动力系数、同步要求等
│   └── DomainMaps.java            # 领域对象 ↔ JSON Map（工具/API/持久化共用）
├── engine/                        # 工程计算（纯 Java，可独立测试）
│   ├── LoadChartService.java      # 性能表插值 + 臂架几何工况筛选（起重性能工具内核）
│   ├── SlingCalculator.java       # 夹角/单肢受力/几何反算
│   ├── GroundBearingCalculator.java# 支腿反力/接地压力/垫板选型
│   ├── SiteConstraintChecker.java # 站位-障碍走廊与净空
│   └── PlanRecommender.java       # 组合枚举、两阶段初核/设计、排序、整改
├── agent/
│   ├── Tool.java/ToolRegistry.java/ToolTrace.java/AgentState.java
│   ├── ModelBrain.java            # 模型大脑抽象（工具决策）
│   ├── DictationParser.java       # 本地替身的中文口述 NLU（规则可复现）
│   ├── StubModelBrain.java        # 本地替身：确定性 tool-calling 脚本
│   ├── LiftingAssistantAgent.java # 工具循环、异常捕获、远程失败回退
│   ├── tools/                     # 6 个工具：parse_dictation / crane_capacity /
│   │                              #   recommend_lifting_plan / sling_check /
│   │                              #   ground_bearing_check / site_obstacle_check
│   └── remote/RemoteLlmClient.java, RemoteLlmBrain.java  # OpenAI 兼容远程模型适配
├── plan/PlanService.java          # 审批状态机 + 报告导出
│   ├── PlanRepository.java        # 本地 JSON 文件库（原子写）
│   └── PlanJson.java
├── report/ReportRenderer.java     # 模型结论 + Markdown 方案书
├── web/AssistantHttpServer.java   # JDK HttpServer：REST API + 托管控制台
├── bootstrap/AppContext.java      # 装配
└── cli/LiftAssistantCli.java       # 命令行入口
src/main/resources/web/console.html# 单文件中文 Web 控制台（原生 JS，无 CDN）
src/test/java/com/lifting/test/LiftingTestSuite.java # 117 项断言（无 JUnit 依赖）
data/
├── cranes.json                    # 吊车性能表 + 索具 + 垫板目录（可替换为真实厂家数据）
├── dictation/single.txt, tandem.txt# 两段演示口述
└── scenarios/single-request.json, tandem-request.json # 结构化请求（CLI/测试用）
build.sh / run.sh / demo.sh        # 构建 / 运行 / 一键演示（自动探测 JDK17+）
build.gradle / settings.gradle     # Gradle 构建（testAll 任务）
```

**工具调用轨迹（与真实 LLM agent 同构）**：`parse_dictation` → 每个作业半径一次
`crane_capacity`（场景一 1 次、场景二 2 次）→ `recommend_lifting_plan` →
`sling_check` → 每台吊车一次 `ground_bearing_check` → `site_obstacle_check` → 最终中文结论。
轨迹在终端、Web 时间线和 API 响应中完整可见（含入参、返回、耗时、错误）。

## 五、HTTP API（`./run.sh serve`，默认 127.0.0.1:8080）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/` | Web 控制台（示例按钮、口述框、工具轨迹、校核卡片、审批操作） |
| GET | `/api/health` | 健康检查（返回当前模型 `local-stub`） |
| GET | `/api/catalog` | 吊车/索具/垫板目录摘要 |
| POST | `/api/scenario/run` | `{"scenario":"single|tandem"}` 跑内置口述，生成并**提交**方案，返回 answer/traces/plan |
| POST | `/api/assistant/chat` | `{"text":"……"}` 任意口述，生成 DRAFT 方案 |
| GET | `/api/plans` | 方案列表 |
| GET | `/api/plans/{id}` | 方案完整 JSON（含需求与推荐结果） |
| GET | `/api/plans/{id}/report` | Markdown 方案书 |
| POST | `/api/plans/{id}/submit` | 技术员提交，body `{"actor":"王磊(技术员)"}` |
| POST | `/api/plans/{id}/approve` | 技术负责人批准，body `{"actor":"李建国(技术负责人)","comment":"…"}` |
| POST | `/api/plans/{id}/reject` | 驳回 |

示例：

```bash
curl -s -X POST http://127.0.0.1:8080/api/scenario/run \
  -H 'Content-Type: application/json' -d '{"scenario":"tandem"}'
```

## 六、离线与模型策略

- **默认本地替身**：`StubModelBrain` + `DictationParser` 不访问网络，中文数字/单位/坐标/
  正则槽位抽取对两段演示与变体写法均有测试覆盖；同一套工具与引擎也是远程模型的工具后端。
- **远程模型接缝**：`--model remote`（或 `LIFTING_MODEL=remote`）时装配 OpenAI 兼容客户端，
  环境变量 `LLM_BASE_URL`（默认 `http://127.0.0.1:8000/v1`）、`LLM_API_KEY`、`LLM_MODEL`；
  连接超时 5s、请求超时 8s，任何网络/协议异常都会在 Agent 循环中**自动回退本地替身**并记录事件。
- **数据与持久化全本地**：性能表在 `data/cranes.json`（运行时优先读工作目录 `./data`，
  jar 内有 classpath 兜底）；方案与报告写 `./lifting-data/`（可用 `--home` 或 `LIFTING_HOME` 改目录）。

## 七、测试与验证

```bash
./build.sh          # 编译主/测代码并运行 117 项断言，全绿才打包 jar
gradle testAll      # 等价的 Gradle 入口
```

测试覆盖：JSON 编解码；性能表插值/越界/几何筛选；吊索公式与夹角单调性、双机整改数值；
支腿反力/压力/垫板选型；两段口述与变体解析；单机/双机推荐的选型、负荷率、80% 严限淘汰、
载荷分配、整改措施；审批状态机守卫与落盘；Agent 工具循环轨迹；HTTP API 端到端（含重复审批 409）。

已在本机（macOS arm64，JDK 17.0.21、Gradle 9.9.2）实际验证：`./build.sh` 117/117 通过、
`./demo.sh` 两场景退出码 0、`./run.sh serve` 各 API 与页面 200、控制台 JS 通过 `node --check`。

## 八、工程口径与免责

- 负荷率控制值（单机 90%、双机 80%）、吊索角度建议值（60°/90°）、动力系数 1.1、
  支腿四支点线性反力模型均为**方案阶段的简化工程口径**，阈值集中在 `Policy.java`，可按企业制度调整。
- `data/cranes.json` 为按常见机型量级整理的**教学示例数据，不代表任何厂家真实性能**；
  正式上线必须替换为厂家随机最新《起重性能表》、真实索具 WLL 与现场勘察/地勘数据，
  并对接更严谨的支腿反力表与地基扩散计算。
- 本系统是**辅助决策**工具：方案必须经技术负责人审批；超过一定规模的危大工程还应按规定组织专家论证。
