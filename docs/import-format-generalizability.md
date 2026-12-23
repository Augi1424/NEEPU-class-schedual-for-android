# 导入文件格式通用性优化规划

> 关联 Issue：#1（https://github.com/Augi1424/class-schedual-for-android/issues/1）  
> 工作分支：`feat/import-format-generalizability`（基于 `main` `f57485b` / v0.1.2 切出）  
> 当前状态：**暂缓开发（Backlog）**。现阶段产品定位为个人自用 + 同校校友小范围分享，不进入 v0.1.3。只有作者明确决定面向外校同学推广时，才启动本分支的功能编码。  
> 合并约定：完成全部 P0/P1 与核心 P2 测试并实机验证后再合入 `main`、打版本标签；提交信息一律使用 `Refs #1`，**禁止写 `Closes #1` / `Fixes #1`**（防止将来合入主干时 Issue 被提前自动关闭）。

---

## 1. 现状基线与代码地图

基线：`v0.1.2`（`versionCode = 3`），Room `version = 2`，`minSdk = 26`，`targetSdk = 35`，无系统权限声明。JUnit/Robolectric 基线 **30 项全过**。解析库目前仅有 **JXL 2.6.12**（只支持 BIFF8 `.xls`）。

相关源码（均位于 `app/src/main/java/com/augi/schedule/`）：

| 模块 | 文件 / 关键入口 | 当前职责与限制点 |
| --- | --- | --- |
| 文件读取 | `domain/TableFileReader.kt` → `read(bytes, fileName)` / `readXls(bytes)` | 按魔数分流；`PK` 头抛错拒绝 `.xlsx`；文本含 `<table`/`<html` 抛错拒绝 HTML 伪 `.xls`；多 Sheet 用 `scoreSheet` 只挑 1 个 Sheet 读入 |
| CSV 解析 | `domain/CsvCodec.kt` → `decodeBytes` / `detectDelimiter` / `parse` | 编码兼容 UTF-8/GB18030/UTF-16 表现良好；`detectDelimiter` 存在 CRLF 清零 bug |
| 通用网格 | `domain/TableGrid.kt` | `valueAt` 已做合并单元格回填，`rawAt` 取原始锚点值，`isMergedNonAnchor` 判断非锚点 |
| 课表解析 | `domain/ScheduleParser.kt` → `parse` / `findFlatHeader` / `parseFlatCsv` / `parseGrid` / `extractTime` | 周视图网格 + 明细表双路径；时间正则与格内行序假设严格 |
| 培养方案解析 | `domain/PlanParser.kt` → `parse` | 强制要求 `code`（`课程编号`/`课程代码`）+ `name` + `credit` 表头；列别名与数值清洗偏窄 |
| 周次编码 | `domain/WeekCodec.kt` → `parse` / `parseTermSet` / `TextNorm` | `parse` 对单双周/奇偶/区间支持好；`parseTermSet` 只认纯数字与分隔符，不认“第3学期” |
| 学分匹配 | `domain/CreditMatcher.kt` → `match` | 同名精确归一匹配，多学分按学期（+50）与学时（+40/+15）打分；`AMBIGUOUS` 返回预选 `credit` |
| 仓库层 | `data/repo/ScheduleRepository.kt` → `rematchSemesterCredits` / `rematchAllSemestersCreditsInternal` / `commitPlanImport` / `commitScheduleImport` | 重算跳过 `creditManuallyEdited`；计数把 `AMBIGUOUS` 的预选学分也算入 `matched` |
| 导入交互 | `ui/MainViewModel.kt` → `startScheduleImport` / `startPlanImport`；`ui/ImportPreviewScreen.kt` | 异常通过 `messages.emit`（Snackbar）短暂展示，长文本提示无法完整阅读或复制 |

---

## 2. 问题复现清单（v0.1.2 探针测试已实测确认）

以下为真实运行代码得到的结果，非静态推测：

1. `.xlsx`（`PK\x03\x04` 头） → `TableFormatException`：“该文件实际是 .xlsx……请用 Excel/WPS 另存为 .xls 或 .csv”。
2. GBK 编码 HTML 表格字节（以 `.xls` 命名） → `TableFormatException`：“该 .xls 实际是网页 HTML 表格改后缀……”。
3. 多 Sheet `.xls`（Sheet1 10 门必修、Sheet2 8 门选修，均含标准表头） → 仅导入 **10 门**（Sheet2 的 8 门静默丢失）。
4. 网格单元格时间写 `1-16（周）[01-02节]`（全角括号） → 整表解析 0 门，抛“识别到星期表头，但没有……解析出任何课程”。
5. 网格单元格时间写 `1-16单周[01-02节]`（无括号单双周） → 同上整表失败。
6. 单元格写 `电路原理 1-16([周])[01-02节]`（课名与时间同行）或 `1-16([周])[01-02节]\n电路原理\n...`（时间在前） → 均失败。
7. 单元格无 `[xx节]` 只写 `1-16周`、左侧为 `第一大节` → 能排入 `1-2` 小节，但 **教室与教师均为 `null`**。
8. 底部备注 `金工实习 7-13周`（无教师名） → 未进入集中实践，仅产生 `infoMessages`：“表尾文字未作为课程时段”。
9. 明细表头为 `课程名称 / 上课星期 / 上课周次 / 上课节次` → 报“未找到星期表头”（`上课周次` 不在 `weeks` 别名中）。
10. 培养方案缺“课程编号”列，或编号列名 `课号` → 抛“未识别到培养方案表头”。
11. 培养方案表头含 `修读学期` 列，值 `3` → 行导入成功，但 `openTerms` 为 `[]`（列别名未匹配）。
12. 培养方案 `开课学期` 值 `第3学期` → `openTerms` 为 `[]`（`WeekCodec.parseTermSet` 对非纯数字 `toIntOrNull` 返回 null）。
13. 培养方案 `学分` 值 `2.5学分` → `credit` 为 `null`（`num()` 只 `.replace("学时", "")`，未去“学分”）。
14. UTF-8 CSV，CRLF 换行，Tab 或 `;` 分隔 → `detectDelimiter` 返回 `','`，首行格数为 1，报“未找到星期表头”（LF 换行下同内容则正常）。

---

## 3. 改造方案与技术选型

### P0：文件容器兼容与基础 Bug 修复

#### 3.1 原生支持 `.xlsx`（无需用户另存）
- **技术路线建议**：优先实现**轻量纯 JVM OOXML 读取器**（`java.util.zip.ZipInputStream` + JDK `DocumentBuilderFactory` / SAX，全部类在 JVM 与 Android API 26+ 均内置），或用成熟轻量 OOXML 流式库。
  - 解析部件：`xl/workbook.xml`（`sheet` 名称、`r:id`、sheet 顺序、`state` 隐藏属性）→ `xl/_rels/workbook.xml.rels`（`Id` → `Target` 路径）→ `xl/sharedStrings.xml`（`si` 下多个 `t` 文本拼接，兼容富文本分段）→ `xl/worksheets/sheetN.xml`（`row`/`c`，按 `r="B3"` 列字母解析真实列下标而非顺序累加，处理稀疏空格！）。
  - 单元格类型：`t="s"`（共享字符串索引）、`t="inlineStr"`（`is/t`）、`t="str"`（公式字符串结果）、`t="b"`（布尔）、默认数值（数值用 `BigDecimal` 去尾零，整数如 `1.0` 输出 `1`，与现有 JXL 处理保持一致；注意纯数字课程编号若为数值单元格可能丢前导 `0` 属源文件如此，字符串单元格完整保留）。
  - 合并单元格：读取 `<mergeCells><mergeCell ref="A1:H1"/>` 转成 `CellSpan`，与 `TableGrid` 现有模型无缝衔接。
- **为什么不直接用完整 Apache POI `poi-ooxml`**：完整 POI 依赖 StAX（`javax.xml.stream`，Android 原生不含）与 XMLBeans，在 Android 上容易出现类缺失/ServiceLoader 报错，且显著增大 APK 体积、拉高方法数。若选用 POI，必须限定轻量子集并在 API 26 真机/模拟器实测 `read` 全流程，而不仅是 JVM 单测通过。
- **安全性**：解析 zip entry 时限制单 entry 解压后大小（防 zip bomb）与 XML 外部实体（`DOCTYPE` 禁用）。

#### 3.2 原生支持 HTML 伪 `.xls`
- 识别条件：非 OLE2、非 ZIP 的文本文件，前 4KB 内（忽略空白/BOM）包含 `<html`、`<table`、`<meta` 或 `<?xml`（SpreadsheetML）。
- **编码识别关键**：国内教务导出的 HTML 常声明 `<meta charset="gb2312">` 或 `content="text/html; charset=gb2312"`，且正文含中文、字节为 GBK。必须先用 ASCII 扫描原始字节前 2KB 提取 `charset`（GB2312/GBK → `GB18030` 解码；UTF-8 → UTF-8），不得直接拿 `decodeBytes` 盲猜。
- 解析器：建议引入 **`org.jsoup:jsoup`**（纯 Java、单 jar 约 400KB、无 Android 不兼容依赖），自动处理不闭合的 `<tr><td>`，解析 `colspan`/`rowspan` 展开为网格并写入 `merges`；单元格内 `<br>` 转 `\n`（对课表一格多课解析至关重要）。
- SpreadsheetML（Excel 2003 XML）若有余力可用 SAX 同步兼容 `<Worksheet>`/`<Row>`/`<Cell ss:Index>`，非首期必须。

#### 3.3 多 Sheet 合并导入
- `TableFileReader` 增加 `readAllSheets(bytes): List<NamedTableGrid>`（保留 `read` 兼容旧签名或直接改调用点）。
- 只收集 `!isHidden` 的 Sheet；每个 Sheet 独立跑表头识别（课表网格找星期行、明细找 flat 表头、方案找方案表头）。
- **只合并识别为同一类型且表头结构匹配的 Sheet**，跳过封面/说明 Sheet：
  - 课表：识别为星期网格的 Sheet 的时段合并进课程（同一课程跨多个 Sheet 按 `originKey` 合并 slot 与 `unscheduledWeeks` 去重）；识别为明细列表的 Sheet 同理合并。若用户把课表导进培养方案入口，继续给出明确拦截。
  - 方案：所有符合方案表头的 Sheet 行合并，`PlanCourseDraft` 与 `PlanCourseEntity` 如需追溯来源 Sheet 可拼入 `categoryGroup` 备注或仅在解析期去重（**避免表结构变动则优先不加列**；若加列必须升 Room 版本 + `Migration` + 迁移测试）。
- 完全重复的同一行（如方案里同一编号同一学期在两页重复列出）在导入前做预去重或保留重复交由预览展示，选择规则需写入文档保持一致。

#### 3.4 修复 `CsvCodec.detectDelimiter` 的 CRLF Bug
- 根因：`when` 分支同时匹配 `'\r'` 和 `'\n'`，`\r\n` 被当成两次换行；第二次执行时 `linesChecked` 仍为 1，触发 `if (linesChecked == 1)` 用 `0,0,0` 覆盖首次保存的统计值。
- 修法：预先把输入按行迭代（`
` 作为整体切分，引号内换行除外），统计**前 N 个非空行**的 `,`、`\t`、`;`（以及可选的 `|`）在每行的一致性（各行列数标准差小且平均列数 > 1 得分最高），不要只快照第 1 行。返回单一分隔符后沿用现有 `parse`。
- 同步补充 `.tsv` 文件识别（非 OLE2/ZIP/HTML 时直接走文本解析已覆盖，无需改入口）。

#### 3.5 导入错误与警告可读性改造
- `MainViewModel` 增加 `importError: MutableStateFlow<ImportErrorInfo?>`（含标题、完整原因、针对性处理建议、原始异常消息可复制），UI 用 `AlertDialog` 展示并提供“复制详情”按钮，替代仅靠 Snackbar。
- 针对常见错误给傻瓜式操作指引，例如：
  - 文件加密/受保护 → 提示去密码后另存；
  - 识别到 0 门课/表头缺列 → 列出**当前识别到的所有表头文字**以及“缺了哪些必需列”，让用户能看懂差在哪；
  - 部分行周次/节次跳过 → 导入预览顶部卡片汇总 `N 行未排入`，点击展开查看原行内容。

### P1：课表解析泛化

#### 3.6 单元格时间正则与预处理
- 在 `ScheduleParser` 解析每个 cell 文本前先归一化：全角 `（）` → `()`，`［］【】` → `[]`，`～〜` → `~`，`–—－` → `-`（保留 `\n` 换行结构！注意不能对含换行整块直接跑 `WeekCodec` 那种去全部空白，要逐行处理）。
- 重构时间正则统一匹配（覆盖 `WEEKS` 中直接带 `单|单周|双|双周|奇|奇数|偶|偶数` 或括号包裹形式）：
  - 支持 `1-16(周)[01-02节]`、`1-16（周）[01-02节]`、`1-16单周[01-02节]`、`1-16周(单周)[1-2节]`（两种括号位置都兼容）
  - 支持 `[3节]` 单节写法、`3-4节` 不带方括号写法（如 `1-16周 3-4节`）
  - 支持中文数字周次/节次（如 `第1-16周`、`第1～16周` 已支持，中文 `一`～`二十` 可选）
- 保留现有的冲突校验（左侧大节 vs 单元格小节不一致时写入 `warnings` 并以单元格 `[xx节]` 为准）。

#### 3.7 网格单元格块结构分类（替代“固定第 0 行是课名”）
将 cell 按**空行分段**（一格多课）后，每段（block）内行分类策略：
1. 找出所有含时间的行 `timeLines`（通常 1 行；若有 2 行时间如两段不同周次且共享课名，需支持同 block 生成多个 slot——现有实现只取 `indexOfFirst` 第一个时间行，多时间行的后半段会被错当教室拼起来！应一并修复）。
2. 非时间行集合 `others`：
   - 形如 `(xxx)` 且内部不含“周/节” → `groupLabel`（教学班/分组）；
   - 课程名候选：优先取**第一个非教师特征、非地点特征、非括号分组的行**；若首行是时间行，则取时间行后第一行非括号行为课名。
   - 地点识别特征：包含常见教学楼/教室关键词（`教`、`楼`、`室`、`阶`、`机房`、`操场`、`馆`、`场`、`实验`、`层` 等）或字母+数字房间号模式（`[A-Za-z]?\d{3}`），或位于时间行之后且不符合人名特征的行。
   - 教师识别：长度 2~4 的纯中文人名（允许 `,`/`、` 分隔多人或含职称括号备注），不要仅凭“在固定下标”判定。
   - 无法可靠分类时：宽松策略保证课程时段与周次一定排进去，把无法判定的文字放入 `note` 并在预览提示人工核对地点/教师，**绝不因为格式细节把整门课丢掉**。
3. 大节兜底分支（无 `[xx节]` 仅 `X周`）也必须调用上述分类器提取教室和教师，而不是只取 `lines.first()`。

#### 3.8 底部备注与明细表扩充
- 底部备注正则放宽为两种都收：
  - `课名 教师 周次`（教师部分允许空格分隔多人姓名，如 `刘智慧,孟凡丽`）；
  - `课名 周次`（无教师名，如 `金工实习 7-13周`）→ 进入 `unscheduledWeeks`，`teacher = null`。
  - 前缀 `备注/说明/注` 或编号 `1.`、`（1）` 先剥离。
- 明细表别名扩充：
  - `weeks` 增加：`上课周次`、`开课周次`、`周次安排`、`上课时间周次`；
  - `day` 增加：`星期几上课`、`上课日`；
  - `sectionRange` 增加：`上课节次`（已有）、`节次范围`；
  - `room` 增加：`授课地点`、`上课教室`、`教学地点`；`teacher` 增加：`主讲教师`、`授课教师`。
  - 表头包含括号后缀时（如 `周次(1-16)`），匹配前先去掉 `(...)`/`（...）` 后缀再查别名（`TextNorm.header` 后增加二次清理）。
- 兼容单列“时间地点”文本格式（如格内为 `1-16周 第1-2节 二教201`，明细表只有 `课程名称` + `时间地点` 一列时）：允许从 `时间地点` 列里用正则分别抽出星期、周次、节次与剩余地点。

### P2：培养方案泛化与学分匹配改进

#### 3.9 培养方案表头与字段解析放宽
- 必填条件改为：仅 `name`（别名增加：`名称`、`课程`）与 `credit`（别名增加：`学分数`、`学分值`、`课程学分`）两列；**`code` 改为可选列**，识别不到编号列时所有行 `courseCode = ""` 仍可正常导入。错误提示改为说明“至少需包含‘课程名称’与‘学分’两列（同时展示文件中实际识别到的表头）”。
- `code` 别名增加 `课号`、`课程号`。
- `term` 别名增加：`修读学期`、`建议开课学期`、`学期安排`。
- `category` 别名增加：`课程类别`、`课程模块`、`课程平台`（注意与 `nature`（`课程性质`）区分，不要把两列混为一谈）。
- 数值容错：
  - `学分` 与 `学时` 字段允许“数字 + 单位后缀”格式：支持 `2.5学分`、`32学时`（用受控正则 `^\s*(\d+(?:\.\d+)?)\s*(?:学分|学时)?\s*$` 提取，不要把纯文字备注里的数字误抓进学分），保留真实 `0.0`；空或非法值仍置 `null` 并记 warning。
  - `WeekCodec.parseTermSet` 增强：剥离 `第`、`学期` 汉字与括号标注（如 `第3学期` → `3`，`3(下)` → `3`），再处理 `1-2` 区间与 `1,3` 列表；支持 `大一上/大二下` 映射为学期号（`大一上=1`…`大四下=8`）。

#### 3.10 课名匹配与候选确认体验
- 在 `CreditMatcher` 保持当前一级精确匹配逻辑不变的前提下，增加**二级宽松候选**（仅在精确池为空或精确池全为 `credit == null` 时触发）：
  - 对课名做“去尾缀”归一：剥离末尾的 `(一)/(二)/(三)/(四)`、`(1)/(2)`、`(上)/(下)`、`(A)/(B)` 等常见学期/层次序号后缀，得到 `baseName`（如方案本身就叫 `信号与系统(B)`，一级精确匹配早已命中，不会误走二级）。
  - 二级匹配**不直接静默定学分**，以需用户确认的形式返回（复用 `AMBIGUOUS` 候选机制或新增明确状态），并在 `reason` 写明“按主课名「XX」匹配到，请核对”，候选芯片列出匹配到的完整方案课名与学分供用户点选。
- `rematchSemesterCredits` / `rematchAllSemestersCreditsInternal` 返回值扩展为数据类 `RematchSummary(matchedCount, unmatchedCount, ambiguousCount)`：把 `m.status == AMBIGUOUS` 的课程单独计数并在提示里写 `已填入 X 门，预选待核对 Z 门，暂未匹配 Y 门（手动改过的保持不变）`；相关 UI 提示与测试同步更新。

#### 3.11 无培养方案/方案不全场景体验
- 确认未导入培养方案库时，课表导入与显示流程顺畅（目前代码支持，需补一条端到端测试锁定该行为）。
- 课表详情页手动填学分体验保持现有「按方案重算学分」可解锁逻辑。
- 提供“导出简单课程学分模板 CSV”能力：配合 3.9 编号列改可选后，用户只需两列 `课程名称,学分` 的 CSV 就能导入方案库建立学分对照。

### P3：面向跨校/多人使用的配套（与通用性绑定收益高）
- **全量数据备份/恢复**：导出一个 `.json` 文本文件，包含 `schemaVersion`（首版设为 1）以及：`semesters`、`courses`、`course_slots`、`plan_courses`（含 `sourceRow < 0` 的手动行与导入行）、待办表、日程表、`gpa_entries`、`settings`（主题模式、默认年级等，具体表名以 `data/db/Entities.kt` 为准）。恢复时在单事务内校验版本，提供“合并导入”或“清空后覆盖”二选一，完成后触发一次未锁定学分重算。
- **通用示例模板**：随仓库 `templates/` 提供两份完全不含个人信息的 CSV 模板（`课程表导入模板.csv`：明细表头格式；`培养方案导入模板.csv`：`课程名称,学分,课程编号,开设学期,总学时,课程体系`），并在 README 说明“任何教务格式只要整理成这几列就能导”。

---

## 4. 单元测试验收矩阵（未来每个用例都要落地为 JUnit 断言）

| 编号 | 输入（合成数据） | 期望结果 |
| --- | --- | --- |
| U01 | `.xlsx` 网格课表（含合并标题、共享字符串、B 列起稀疏列、2 个 sheet 其中 1 个隐藏） | 读成正确 `TableGrid`（`CellSpan` 正确），成功解析出全部课程与时段 |
| U02 | `.xlsx` 培养方案（`t="inlineStr"` 与 `t="s"` 混合，数值单元格与字符串编号混合） | `PlanParser` 全部解析，字符串编号前导 `0` 不丢 |
| U03 | GBK 编码 `<meta charset="gb2312">` HTML 表格 `.xls`，含 `rowspan`/`colspan` 与 `<br>` 分隔的格内多课 | 无需另存直接解析，合并范围正确、一格两课拆成两门课时段 |
| U04 | Sheet1 10 门必修 + Sheet2 8 门选修 + Sheet3 说明页（均可见） | 培养方案合计导入 **18 门**，说明页被跳过 |
| U05 | CRLF (`\r\n`) + Tab / `;` / `,` 三种分隔符 CSV；LF (`\n`) 同样三组 | 6 组 `detectDelimiter` 全部识别正确，`parse` 后首行均为 4 格并解析出 1 门课 |
| U06 | `1-16（周）[01-02节]`、`1-16单周[01-02节]`、`1-16周 1-2节`、`1-16周[3节]` | 全部识别；单周展开周数恰为 8（奇数周） |
| U07 | 课名与时间同行、时间行在前课名在后、时间行后紧跟教学班 `(A1)` | 课名正确提取为“电路原理”，教学班/教师/教室各归其位 |
| U08 | 一格两段不同周次时间（同一课程名、无空行分隔的两行不同时间） | 生成 2 个正确时段的 `ParsedSlot`，不把第二段时间行拼进教室 |
| U09 | 底部备注 `金工实习 7-13周`、`电路实验 李某,王某 3-8周` | 前者以 `teacher=null` 进入 `unscheduledWeeks`，后者教师正确且周次正确 |
| U10 | 明细表头 `课程名称 / 上课星期 / 上课周次 / 上课节次 / 授课地点` | 正确走 `isFlatCsv` 分支导入，教室为“授课地点”列值 |
| U11 | 方案表无编号列，仅 `课程名称,学分,修读学期`，行 `电路原理,2.5学分,第3学期` | 正常导入，`credit = 2.5`，`openTerms = setOf(3)`，`courseCode = ""` |
| U12 | 课表 `信号与系统(一)`（方案无精确同名），方案有 `信号与系统`（2.5 学分） | 返回待确认候选结果（不静默自动定死），候选列表包含 2.5，用户点选后锁定学分 |
| U13 | 重算时包含 1 门 `AUTO_SCORED`、1 门 `AMBIGUOUS`、1 门 `NOT_IN_PLAN`、1 门手动锁定课 | `RematchSummary` 分别报告 1 已填入、1 待核对、1 未匹配，手动锁定课学分未变 |
| U14 | 无培养方案库时导入课表 `.xls` | 课表与时段完整入库显示，学分留空，不报错不崩溃 |
| U15 | 备份包含手动方案行、手动锁定课、待办、日程、GPA 的 JSON 导出 → 全新数据库恢复 | 所有表记录数、字段、手动锁定标记与 GPA 数值逐一相等 |

---

## 5. 工程、隐私与发布红线（不可违反）

1. **隐私**：真实教务文件含姓名、学号、成绩，**绝不提交进 `src/test/resources`、Git 历史或 APK**；单测只用合成构造数据，真表回归用 `-PcourseappCurrentSchedule` / `-PcourseappOldSchedule` / `-PcourseappPlan` 传入本机路径（不传则 `Assume` 跳过）。文档、注释、Issue 中不写真学号和真分数。
2. **权限**：保持零系统权限声明（纯本地解析不需要 `INTERNET`、存储或任何通知权限；SAF `OpenDocument` 已够用）。
3. **数据库**：新增/修改 Room 实体字段或表必须升 `AppDatabase.version`、写显式 `Migration` 并在 `KebiaoApp` 注册，配旧版本迁移测试（参照现有 `RoomV2FeaturesAndMigrationTest` 做法）。避免为记录来源 Sheet 这种小事轻易加列。
4. **包体积**：选型 `.xlsx` / HTML 解析库时，关注对 APK 体积的影响（当前 APK 约 11 MB），引入新依赖后检查 `assembleDebug` 产物大小与方法数。
5. **构建环境**：工程在中文路径时，单测须同步到纯英文镜像目录（如 `C:\kebiao-build`，排除 `.git/build/local.properties` 等）执行 `testDebugUnitTest`，避免 JVM `-Dfile.encoding=UTF-8` 引发的测试类加载失败。
6. **版本策略**：作者明确启动推广前不合入 `main`、不改 `versionName`；启动开发后每个里程碑跑全量 `testDebugUnitTest`（30 项基线 + 新增用例全部通过）并实机回归再考虑合并与发版。
