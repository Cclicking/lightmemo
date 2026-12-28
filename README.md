# LightMemo · 轻食记

拍照、描述或手动记录一餐，拆分食物组成、匹配营养数据库，追踪每日摄入与目标；也可以在「饮食助手」里用对话记餐、制定计划、查看周报，或让它帮你决定下一餐吃什么。

[更新日志](docs/CHANGELOG.md) · [离线营养数据库](docs/nutrition-databases.md) · [MCP 连接说明](docs/mcp-service.md) · [开源许可证](#开源许可证)

---

## 功能展示

以下截图来自当前 Debug 构建的 Android 模拟器（1080 × 2400），已开启玻璃特效与顶部渐变模糊；饮食记录与助手对话均为展示用示例数据。

### 今日与统计

- **摄入总览**：查看每日热量、蛋白质、碳水与脂肪，对照目标展示进度；支持周视图与月视图。
- **饮食记录管理**：按早餐、午餐、晚餐和加餐整理，支持编辑、调整份量、多选删除与“再记一次”。
- **统计与热力图**：查看日均摄入、达标天数、餐次占比、每日摄入趋势和用餐规律，点击热力图标题切换营养指标。
- **热量差**：连接 Health Connect 后查看摄入与消耗的差值；统计卡片可拖动排序、隐藏和恢复。

<p align="center">
  <img src="docs/readme_pics/Today.png" alt="今日页面：热量、营养素与早餐记录" width="260">
  <img src="docs/readme_pics/TodayMeals.png" alt="今日页面向下滚动：午餐、晚餐与加餐的餐食卡片" width="260">
  <img src="docs/readme_pics/Statistics.png" alt="统计页面：日均摄入热力图、饮食结构与用餐规律" width="260">
</p>
<p align="center">
  <img src="docs/readme_pics/StatisticsBalance.png" alt="统计页面下方：用餐规律时间轴、热量差与摄入趋势图" width="260">
</p>

### 记录一餐

- **多种录入方式**：支持拍照、相册、文字描述、手动填写与预设食物，记录时可补充餐次、时间、备注和饮食标签。
- **智能识别对话**：描述吃下的食物，由 AI 逐项确认份量；“记不清”时可按常见份量估算，生成结果后核对保存。
- **拆分与核对**：按菜品展示食物组成、重量区间、置信度与营养来源，支持更换成分、调整重量并即时重算；数据库未收录时可使用 AI 估算营养。
- **匹配确认**：结合中英文别名检索，检查食物种类、生熟与烹饪方式；有候选待选择或单个成分超过 800 kcal 时显示“需确认”。
- **个人食物记忆**：保存后学习份量、组成与数据库选择，下次识别可复用稳定的历史数据；支持查看和清除，同一照片在 48 小时内可选择复用上次结果。
- **后台识别进度**：离开应用后仍可继续处理，支持阶段进度、取消和重试；Android 16 实时更新通知的展示效果取决于设备系统支持。
- **MCP 服务**：设置 → AI 设置 → MCP 服务，连接小爱查询当天摄入与目标，或通过文字描述发起识别，核对后保存。详见 [连接说明](docs/mcp-service.md)。

<p align="center">
  <img src="docs/readme_pics/Record.png" alt="添加食物：餐次切换、吃了什么、本餐说明、时间、备注与拍照识别入口" width="260">
  <img src="docs/readme_pics/RecordDetail.png" alt="记录详情：热量与营养素进度、食物组成部分" width="260">
  <img src="docs/readme_pics/Edit.png" alt="编辑记录：餐次、食物名称与重量、营养进度和组成部分来源" width="260">
</p>

### 饮食助手

- **对话记录饮食**：直接说“午餐吃了鸡胸肉、糙米饭和西兰花”，助手会追问份量并给出常见克重选项，再把结果整理成“本餐食物”草稿卡，核对后一键记入今日饮食。
- **修改与撤销**：支持在对话中修改某条记录的份量、删除记录、把某餐照搬到另一天，以及撤销上一步操作。
- **饮食计划**：按减脂等目标制定一周计划，区分训练日与休息日，卡片展示日均目标、计划天数与训练 / 休息日数量，可预览后应用到进阶目标。
- **计划执行与营养缺口**：询问“上周计划执行得怎么样”“今天还差多少蛋白质”，卡片展示达标率、目标内天数与剩余量。
- **周报、餐次对比与历史查询**：查看饮食周报与每日摄入折线、对比两天的餐次热量，或按天查询某一餐吃了什么。
- **饮食建议卡片**：结合当日营养目标推荐下一餐，附一句推荐理由与营养构成，支持喜欢、换一个以及直接记录。
- **多会话管理**：支持新建对话与切换历史会话，对话记录与草稿保存在应用本地。

<p align="center">
  <img src="docs/readme_pics/Assistant.png" alt="饮食助手：欢迎页、示例提问、输入框与底部导航" width="260">
  <img src="docs/readme_pics/AssistantMenu.png" alt="饮食助手：新建对话与历史会话列表" width="260">
  <img src="docs/readme_pics/AssistantMealQuestion.png" alt="对话记餐：助手追问份量并给出克重选项" width="260">
</p>
<p align="center">
  <img src="docs/readme_pics/AssistantMealDraft.png" alt="对话记餐：本餐食物草稿卡，核对份量与热量后确认记录" width="260">
  <img src="docs/readme_pics/AssistantPlan.png" alt="饮食助手：一周饮食计划卡片，展示日均目标、计划天数与训练日休息日" width="260">
  <img src="docs/readme_pics/AssistantExecution.png" alt="饮食助手：计划执行卡片，展示热量达标率与目标内天数" width="260">
</p>
<p align="center">
  <img src="docs/readme_pics/AssistantGap.png" alt="饮食助手：营养缺口卡片，展示蛋白质已摄入、目标与完成度" width="260">
  <img src="docs/readme_pics/AssistantWeek.png" alt="饮食助手：饮食周报卡片，展示日均摄入与每日折线图" width="260">
  <img src="docs/readme_pics/AssistantCompare.png" alt="饮食助手：餐次对比卡片，展示当日与前一日的热量差" width="260">
</p>
<p align="center">
  <img src="docs/readme_pics/AssistantHistory.png" alt="饮食助手：历史餐食查询卡片，列出某一餐各食物及热量" width="260">
  <img src="docs/readme_pics/Recommend.png" alt="饮食助手：饮食建议卡片，展示推荐菜品、营养构成与换一个、记录按钮" width="260">
</p>

### 每日目标

- **一般目标**：设置每日热量、蛋白质、脂肪和碳水；根据个人资料、活动水平和健身目标提供参考值，修改时可选择是否覆盖历史目标。
- **进阶目标**：按周为训练日与休息日分别设置不同目标，支持按天覆盖和沿用，也可由 AI 根据近期饮食记录与训练安排制定计划，或导出资料给外部 AI 后粘贴回来。

<p align="center">
  <img src="docs/readme_pics/Target.png" alt="每日目标：进阶目标的周视图，标注训练日与休息日，支持 AI 制定计划" width="260">
</p>

### 数据管理与诊断

- **离线营养数据库**：内置 USDA SR Legacy、Foundation、FNDDS、中国食物成分表与 TFDA 食品营养成分（支持简繁体检索），可在“数据库浏览”中搜索并按数据源筛选；数据管理中可独立开关五套离线库与 USDA 在线 API。
- **缓存管理**：默认在启动时自动清理 7 天前的临时拍照文件、识别缓存和计划导出文件，也可以随时手动清理，不会影响饮食记录与已保存的照片。
- **备份与导出**：支持完整备份和恢复；也可单独导出饮食记录与营养数据，便于交给 AI 分析。完整备份包含 API Key；食物数据导出不含配置、个人资料与照片。
- **本地诊断**：关于 → 诊断信息，查看最近 30 天的识别成功率、耗时、匹配及推荐统计，支持 JSON 导出和清空。
- **识别日志**：可手动开启日志模式，记录识别阶段与请求耗时，最多保留 300 条事件，支持导出与清空；不保存密钥、照片、食物名称或接口响应正文。详见 [识别日志说明](docs/recognition-log-mode.md)。

<p align="center">
  <img src="docs/readme_pics/Databases.png" alt="数据管理：个人食物记忆、五套离线营养数据库与 USDA 在线 API 的独立开关" width="260">
  <img src="docs/readme_pics/DatabaseBrowse.png" alt="数据库浏览：搜索 chicken 查看离线数据库中的食物条目与热量" width="260">
</p>

### 引导、提醒与桌面小组件

- **首次使用引导**：逐步填写个人资料、每日目标与识别服务，也可跳过并在设置中稍后配置。
- **桌面小组件**：提供连续记录、今日摄入、饮食建议和快捷记录，支持调整样式与点击动作。
- **快捷方式与提醒**：支持桌面长按图标快捷录入，以及早餐、午餐和晚餐提醒。

## 界面

HyperOS 风格界面，基于 Miuix 与液态玻璃效果构建，可在个性化设置中调整配色与特效。

| 区域 | 表现 |
|------|------|
| 底栏 | 胶囊玻璃导航，支持拖动切换；圆形记录按钮支持按压与拖动形变 |
| 顶栏 | 可折叠大标题、渐进模糊与液态图标按钮 |
| 卡片与弹层 | 圆角卡片、毛玻璃底部弹层与 Glass 选择器 |
| 个性化 | 预设与自定义配色、玻璃特效开关、顶部渐变模糊与范围调整 |

<p align="center">
  <img src="docs/readme_pics/Personalize.png" alt="个性化设置：配色方案、显示餐次热量、玻璃特效与顶部渐变模糊开关" width="260">
</p>

---

## 技术

### 栈

- **Kotlin** + **Jetpack Compose**（BOM 2025.10）+ **AGP 9** / JDK 21
- **UI**：Maven Central `miuix-glass`（`top.yukonga.miuix.kmp:*-android:0.9.5-rc06`）
- **持久化**：Room 饮食记录与本地学习数据 + DataStore 设置（兼容迁移旧版 JSON 日志）；饮食助手对话与草稿以 JSON 保存在应用私有目录
- **网络**：OkHttp + kotlinx.serialization
- **图像**：Coil 3
- **识别与对话**：OpenAI 兼容 `chat/completions` Vision（菜品拆解、估重、审核）与文本对话（饮食助手）
- **营养库**：
  - USDA FoodData Central SR Legacy 离线库（约 7,793 条，确定性计算）
  - USDA Foundation 2026-10 v2 离线库（419 条完整宏量）
  - USDA FNDDS 2021–2023 离线库（2024-10 发布，5,431 条完整宏量）
  - 中国食物成分表第 6 版离线回退（约 1,635 条完整宏量）
  - TFDA 食品营养成分离线库（2026-10，2,160 条完整宏量），支持简繁体名称、俗名及英文检索
  - 三套 USDA 离线库联合检索，同分优先 Foundation → SR Legacy → FNDDS。所有启用的离线库均未可靠匹配时才尝试可选 USDA 在线 API
  - 原名及中英文检索词共同召回；自动匹配校验食物身份、生熟和做法，FNDDS 配方含额外油脂或配料时需明确匹配
  - 数据库页面可分别筛选五套离线数据，数据管理中可独立开关各数据源；导入来源、校验和与复现命令见 [离线营养数据库](docs/nutrition-databases.md)

### 模块结构

```
app/
├── ui/          页面、饮食助手卡片与对话、液态玻璃组件、特效（highlight / edge light / overscroll）
├── data/        FoodLog 仓库、设置、预设食物、目标计划、临时缓存、校验
├── domain/      Nutrition / FoodLog / MealType / 推荐、营养缺口与计划执行计算
├── network/     Vision 客户端、USDA FDC 客户端
├── recognition/ 识别流程、匹配与缓存
├── mcp/         MCP 服务
└── viewmodel/   Today / Stats / Add / TargetPlan / Settings / Backup
```

### 构建

```powershell
# 需 JDK 21 + Android SDK 37.2，local.properties 配置 sdk.dir
.\gradlew :app:assembleDebug
.\gradlew :app:testDebugUnitTest
```

APK：`app/build/outputs/apk/debug/app-debug.apk`

Miuix 依赖由 Gradle 从 Maven Central 获取，版本统一在 `app/build.gradle.kts` 中指定。图标使用 `miuix-icons-symbol-android`。

### 应用更新

应用启动时通过 Gitee 检查最新 Release，也可在关于页手动检查更新；发现新版本后可打开发布页面下载 APK。版本变化见 [更新日志](docs/CHANGELOG.md)。

### 使用前配置

1. 首次启动按引导填写个人资料与每日目标，也可跳过后在设置中补充。
2. 配置识别与对话服务的 API Key；默认提供 DeepSeek 配置，也支持其他 OpenAI 兼容服务的 Base URL、API Key 和模型名。
3. 后续可从饮食助手页右上角的设置图标进入设置，调整目标、AI 设置、数据管理、外观与小组件。
4. 可选填写 USDA FDC API Key；内置离线营养数据库无需此密钥。

## 开源许可证

Copyright © 2026 Clicking

轻食记的项目代码采用 [GNU Affero General Public License v3.0](LICENSE)（`AGPL-3.0-only`，仅限第 3 版）。在应用的「关于 → 开源许可证」中可离线查看全文。

第三方代码、依赖和营养数据各自适用原有授权条款，详见[第三方许可与来源说明](docs/THIRD-PARTY-NOTICES.md)。其中，中国食物成分回退库不在本项目的开源授权范围内，公开分发或商用前请先取得相应授权。
