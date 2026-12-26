# 离线营养数据库

应用使用每 100g 可食部的热量、蛋白质、碳水化合物和脂肪，乘以组成重量计算营养。
本次扩充未改变营养模型；原始数据中的微量营养素、份量重量、配方明细未打入应用。

## 已内置的数据

| 数据源 | 快照 | 保留条目 | 资产 |
| --- | --- | ---: | --- |
| USDA Foundation | 2026-10 CSV v2 | 419 | `fdc_foundation_macros.tsv.gz` |
| USDA SR Legacy | 2018-04（最终版） | 7,793 | `fdc_sr_legacy_macros.tsv.gz` |
| USDA FNDDS | 2021–2023，2024-10 发布 | 5,431 | `fdc_fndds_macros.tsv.gz` |
| 中国食物成分表 | 第6版，上游2026-09英文增强版 | 1,635 | `china_food_composition.tsv.gz` |
| TFDA 食品营养成分 | 2026-10-05 | 2,160 | `tfda_macros.tsv.gz` |

USDA 合计 13,643 条，加上两个中文库共 17,438 条。不同数据库的条目可能描述相同食物，
该总数不是去除食物语义重复后的品种数。来源及版本保存在每条 `NutritionReference.dataType` 中，
USDA 保留原始 FDC ID，中国食物成分表保留食物编码，TFDA 保留整合编号。旧记录中的引用不做替换。

## 官方下载与校验和

核查日期为 2026-12-26。[USDA 官方数据下载页](https://fdc.nal.usda.gov/download-datasets/)。

Foundation 使用 [2026-10 CSV v2 ZIP](https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_foundation_food_csv_2026-10-29.zip)（2026-11-19 修正版）。

- 下载包 SHA-256 为 `c3158a5d1b758f56ef20ec76d93603d2bf872e739d51f5f3079e3ef46181351a`。
- 共 498 条主食物，保留四项完整的 419 条，跳过 79 条不完整记录。
- 与 2026-04 快照相比增加 52 条，原 367 条名称和四项数值不变。
- 热量取自 2048 的 305 条、2047 的 83 条、1008 的 31 条。
- 生成资产 SHA-256 为 `c98cf0f6fecfc0dd0384146845ad4d86592ddd2828151a9cc472314238dbd053`。

TFDA 使用[食品營養成分資料集](https://data.gov.tw/dataset/8543)的 [CSV 下载包](https://data.fda.gov.tw/data/opendata/export/20/csv)。
该链接随上游更新。此次 ZIP 内的 `20_2.csv` 时间为 2026-10-05。

- 下载包 SHA-256 为 `9aeb0cdbefad3f82be9b4089f044c8d0bc087a6b7453ba96832d126ff6ea3aa1`。
- 按整合编号聚合 2,213 个样品，保留 2,160 个，跳过 53 个缺项样品。原始每 100 克数据采用熱量（kcal）、粗蛋白、總碳水化合物和粗脂肪（g）。不用“修正熱量”或每份含量替代。
- 生成资产 SHA-256 为 `7e68c22206806e286966236513abf88521d938284e9151b492426bb3829be191`。
- 数据适用[政府資料開放授權條款第 1 版](https://data.gov.tw/about/doc?chapter=14&doc=5)，署名见[第三方来源说明](THIRD-PARTY-NOTICES.md)。

FNDDS 使用 [2021–2023 JSON ZIP](https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_survey_food_json_2024-10-31.zip)。

- 下载包 SHA-256：`dfb06ae7ddc397ccd570b91c14b75438ab2ba39f64f22d321f61d4a52a77f3eb`
- 原包 5,432 条；`Milk, human`（FDC ID 2705383）没有营养值，跳过；保留 5,431 条。
- 热量均取自 1008。
- 生成资产 SHA-256：`73f177eaf42ab7af69ce5c823fe1c7cca96f650305953b383d4b39f28645e413`

上述哈希标识本次实际获取的文件，官方若重新发布同名文件应重新核对。
USDA 数据许可说明见 [第三方来源说明](THIRD-PARTY-NOTICES.md)。

## 导入规则与复现

`tools/generate_fdc_asset.py` 接受解压后的 CSV 目录、官方 CSV/JSON ZIP 或 JSON 文件。
按 FDC ID 排序，gzip 时间戳固定为 0，同一输入可生成相同资产。

- 仅导入主食物记录，排除采样、实验和市场采购记录。
- 热量依次选择 2048（Atwater Specific）、2047（Atwater General）、1008（Energy），均为 kcal。
- 宏量字段使用 1003（蛋白质）、1005（碳水）、1004（脂肪），均为 g。
- 四项必须完整且为有限非负数；缺失不补零，不用 kJ 代替 kcal，也不从宏量反推热量。
- 合法的零值保留；FDC ID 重复或导入结果为空时失败。

在项目根目录运行，下载包放在忽略版本控制的 `build/nutrition-import/`：

```powershell
python tools/generate_fdc_asset.py build/nutrition-import/foundation-2026-10-csv-v2.zip app/src/main/assets/fdc_foundation_macros.tsv.gz
python tools/generate_fdc_asset.py build/nutrition-import/fndds-2021-2023.zip app/src/main/assets/fdc_fndds_macros.tsv.gz
python tools/generate_tfda_asset.py build/nutrition-import/tfda-2026-10.zip app/src/main/assets/tfda_macros.tsv.gz
python -m unittest discover -s tools -p "test_generate_*_asset.py"
```

`tools/generate_tfda_asset.py` 接受 UTF-8 CSV 或内含 CSV 的 ZIP，按照文件内容识别压缩格式。脚本校验四项单位，拒绝同一编号下重复的营养字段或不一致的名称和状态，同一输入可重复生成相同资产。

## TFDA 名称和匹配

TFDA 默认开启。数据管理中可单独关闭，旧备份缺少该字段时沿用默认值。数据库浏览可单独筛选 TFDA。
诊断页把两个中文库合计为中文离线命中，记录和候选按来源及原始编号区分。

`food_name_variants.txt` 每行是繁体字和对应简体字，初始字表根据两库食物名称和俗名通过 Windows LCMapStringEx 转换并校正。运行时只在本地对检索词和食物名做逐字归一化，不转换用户输入的原始记录。新增数据时需检查新增异体字。
样品状态从内容描述的“樣品狀態”中提取，标注生、熟、干制、湿面、冷冻和去汤等差异。举例来说，雞蛋麵显示为“鸡蛋面（干制）”。

自动选择 TFDA 需要中文完整名称唯一命中，并通过食物身份、状态和做法检查。英文、俗名或不完整的配方名称可用于查找候选。仅输入“珍珠奶茶”时可手动选择糖度。

完整主名称比别名、去除形态词后的名称优先。“洋芋片”保留薯片含义，“土豆片”仍可匹配马铃薯。“黑豆干”和“黑豆（干）”分开匹配。明确写出的炒、煎、炸不能相互替代，“炒鲭鱼”和“鲭鱼（炒）”可匹配同一条目。中英文同时查询时，如果 TFDA 有唯一的完整中文名称，且其英文名和做法也符合检索词，优先于宽泛的英文结果。

两个中文库都启用时，完整主名称相同、每 100 克热量相差至少 100 kcal 的条目（如豆腐皮、油条）留给用户确认。此阈值用于筛查同名差异。自动查询不会转用英文或在线结果绕过确认，候选列表仍保留两个来源。AI 补充估算后，有待选候选的成分仍显示“需确认”。其他同分候选优先中国食物成分表。

## 运行时匹配

三套 USDA 库共同参与排序，相关程度相同时优先 Foundation、SR Legacy、FNDDS。
英文检索通过内存关键词倒排索引召回可能得分的条目，再执行原有排序和校验；索引保留原始来源顺序，
不改变同分优先级。匹配先尝试全部启用的离线来源，可靠命中后直接返回，仅在离线未命中时联网查询。
识别阶段检查是否存在待确认候选时，发现本地候选即返回，避免为候选标记再次等待联网搜索。
同餐的完整查询去重后最多并发匹配 3 项，同次查询复用在线结果判断候选；原始组成的 ID 和重量分别保留。
候选选择器先展示离线结果，再补充在线结果，关闭或选定候选会取消剩余搜索。
中国库在加载时预计算名称、别名、生熟做法和主名称二元字串，查询特征每次只解析一次；全库候选评分规则和排序保持一致。
中国库候选索引覆盖别名精确匹配、主名称二元字串与单字包含，以及英文词召回，减少需要实际评分的条目；召回后继续执行原有评分与校验。
所有来源都要通过食物身份、生熟和做法检查才能自动采用；候选展示可保留较宽泛的结果供用户确认。
FNDDS 中未说明具体食物/做法的 NFS、NS 条目，以及检索词未明确指定的配方、加油或附加食材，
不直接替代普通食材。整菜作为一个组成采用时，不应再次计入已包含的油或配料。

三套 USDA 离线库在诊断统计中均归为 USDA 离线命中，数据库浏览支持各自独立筛选。

常用检索词支持全角 `［别名］` 和多个顿号分隔的别名。“块、片、丝、丁”等形态词仅在查询的
剩余部分为已知食物时去掉，不更改数据库条目的别名，避免把牛肉部位“黄瓜条”当作黄瓜。
青椒同时召回甜椒与青尖椒，优先采用甜椒；青菜按原表中的“小白菜［青菜］”别名匹配。
橘子／桔子统一查找橘类水果；果汁、糖渍或罐头不能自动替代普通水果。

英文匹配区分 cucumber 与 sea cucumber、broccoli 与 broccoli raab/rabe，以及 chicken 与 soy/mock chicken。
候选排序优先普通食材，腌制等加工食品仍可在相关查询中作为候选选择。
未指定部位和具体做法的熟鸡肉可以匹配同类熟制鸡肉；用户明确指定的部位、做法和生熟要求仍保留。
