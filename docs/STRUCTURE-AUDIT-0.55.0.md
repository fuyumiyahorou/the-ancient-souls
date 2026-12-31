# 0.55.0 建筑与探索目标对照审计

依据 `build/tas_0546_baseline/src` 与 `the-ancient-souls/src` 的源码、数据和定向验收入口。下表描述静态差异与设计意图。实机生成、视角截图、通路、战利品与耗时均需另据对应版本的结果判定。阶段 I 至 VI 对应源码的 0 至 5，表中的阶段指生成条件下限，玩家还须能抵达相应维度。

## 结构注册与布局

`data/the_ancient_souls/worldgen/structure` 的 24 个定义沿用原 ID 与配置。17 组 `structure_set` 都用 `random_spread`，13 组缩小 `spacing`，4 组保持原值。各组的 `separation`、盐值和成员未变。表中未列成员时，结构 ID 与组名相同。单位为区块。

|维度|组名及成员|旧间距 → 新间距|分离参数|阶段|布局改动及复查重点|
|---|---|---|---|---|---|
|主世界|illager_post|20 → 19|8|I|CityPlan 的门坡、墙边坡地及营房，查小型据点两侧是否埋门|
|主世界|illager_camp|29 → 26|11|II|CityPlan 分化功能房屋脊与工作区，查营房间通路|
|主世界|illager_city|42 → 38|16|III|CityPlan 王厅交叉山墙、窗饰、四向坡道，查战斗区净空|
|主世界|cursed_crypts · blood_crypt、haunted_crypt、moon_crypt|23 → 21|14|I|CryptPlan 以入口纹章、色材区分三墓，拱肋与后室工作区共用平面|
|主世界|ancient_delve|32 → 28|12|II|DelveGate、DelveMaze、DelveRooms 增设入口与回廊，入口外坡另有限高差检查|
|主世界|tide_sanctum|28 → 25|12|II|RealmArcades 贝壳形灯井、系泊柱和内廊，查水面入口及潜入通道|
|主世界|western_domains · cyclops_cavern、medusa_temple、minotaur_labyrinth、kraken_wrecks|19 → 18|9|II、III、III、III|WesternPlan 分别采用独眼门、蛇眼柱廊、牛首下行入口和残船群，查下行净空、台地边缘与潜水路径|
|下界|royal_crypt|32 → 29|18|I|CryptPlan 王陵门冠、穹顶与侧室，南出口可能抵达岩壁，需检查掘进路线|
|下界|tribal_outpost|14 → 14|7|III|TribalPiece 收窄边角与入口，查前哨进出|
|下界|tribal_seat|11 → 11|6|III|TribalPiece 大型聚落轮廓与门区，查台基和房间可达性|
|下界|golden_court|20 → 20|10|III|CourtLayout 柱墩、日轮门饰、金库、营房和铸币所屋顶，查熔岩岸边衔接|
|下界|infernal_fortress|25 → 23|12|III|FortressPlan 角塔、拱门、壁肋和室内装备，查桥路与中庭|
|下界|ember_citadel|28 → 25|12|III|RealmArcades 阶梯烟道与内廊，查旧桥及临熔岩玻璃墙|
|下界|cerberus_ruins|27 → 25|13|IV|WesternPlan 三口拱炉、烟道与工坊，查中央通道|
|末地|end_relics · end_harbor、lost_settlement|17 → 17|8|I|PalacePlan 旧港双栈桥及船队壁画，聚落分出书房、采石台、织机等残室|
|末地|void_nests · void_nest、ancient_void_nest|17 → 16|8|I|NestPiece 四向豁口、晶簇和钩状巢缘，古巢有双层断齿，查着陆区|
|末地|astral_court|28 → 25|12|IV|RealmArcades 交叉双弧、配重与内廊，查悬空入口落脚点|

间距决定候选网格。若其他条件相同，无限平面上候选密度的理论比约为旧间距平方除以新间距平方。地形、阶段、群系、结构避让和同组抽选都会筛掉候选。例如果仅按四种西方遗址分别乘以全组候选数，会高估命中数。王陵搜索器 `RoyalSearch` 从当前放置器读取间距。

## 新增目标

`waypoints` 是一个配置地物，沿 `biome_modifier → placed_feature → configured_feature → Waypoints.place → Layouts` 放置。下列名称也对应各自的 `chests/waypoints/<id>` 表。挑战列依照 `Waypoints.challenge` 的守卫标记。开桶时另受权限、难度、刷怪规则和出生空间限制。

|维度|ID|目标|阶段|挑战守卫|
|---|---|---|---|---|
|主世界|pavilion|驿道茶棚|I|无|
|主世界|press|林间榨坊|I|无|
|主世界|loom|晒布工坊|I|无|
|主世界|kiln|陶匠窑场|I|无|
|主世界|smokehouse|雪原熏棚|I|无|
|主世界|windmill|山脊风车|I|无|
|主世界|spring|引水泉庭|I|无|
|主世界|raft|渔夫筏站|I|无|
|主世界|cellar|地下酒窖|I|僵尸|
|主世界|redoubt|箭卫壁垒|II|掠夺者|
|主世界|siphon|沉井泵房|III|骷髅|
|下界|fungus|菌木苗圃|I|无|
|下界|reliquary|魂骨祭台|I|骷髅|
|下界|slag_run|熔渣栈桥|III|岩浆怪|
|下界|bellows|鼓风铸台|IV|烈焰人|
|末地|orchard|紫颂花圃|I|无|
|末地|orrery|碎星仪|I|无|
|末地|spire|飞阶塔|IV|末影螨|
|末地|fracture|断环阵|V|潜影贝|

另有两类新外岛遗址依附既有 `island_flora` 地物。它们由 `EndIslands → IslandRuin` 选择，自带独立造型。

|分支|构造|抽样时的区别|
|---|---|---|
|observatory|镜片、双配重、观测桌|复用 orrery 战利品表，缺少据点原位标记|
|wreck|舷梯、船肋、桅杆及破帆|复用 orchard 战利品表，缺少据点原位标记|

## 既有地物、原版附属建筑与专用场景

这些对象要另外检查。单独遍历模组结构注册表会漏掉整类目标。

|维度|入口或分支|0.54.6 → 0.55.0 的主要变化|需要实机核对|
|---|---|---|---|
|主世界|wayfarer_ruin · WayfarerLayout|三种气候驿站沿用 9×9 院落，增加信号楼、爬梯、制图与制作区|正门、双侧廊、顶层、传送落脚点|
|主世界|同一地物的 WayfarerStop · bark、camp、dig|完整驿站落选后依次尝试平地与一格缓坡，3×3 剥皮架、半帐篷、吊锤试坑|林下净空、海滩支撑、液体与树干避让，同候选最多一处补给|
|主世界|VillagePost|村庄传送石旁的灯柱可按空地扩展挡墙|交易、村路和落地位置|
|主世界|trial_spire|TrialSpire、SpireMasonry 将新塔从 4 层扩至 8 层，区域 6×6 改 5×5，II 起，距世界原点至少 256 格|逐层奖励、跳层、撤离、旧四层存档|
|主世界|snow_tomb、snow_tomb_dungeon|Landmarks 与 Dungeon 改造冰冢、石棺及地下室|雪坡入口与召唤区|
|下界|ruined_foundry、ruined_foundry_dungeon|同两类实现改造炉口、回烟道和地下熔炉区|熔岩及下行路径|
|末地|crystal_hollow、crystal_hollow_dungeon|同两类实现改造晶洞外缘和深层厅室|悬空边缘、竖向回程|
|主世界、末地|sunken_city、sky_crossing|FrontierRuin 分别增加高窗、废屋和倒悬龙骨|深海潜行与桥底断口|
|主世界|drake_surface、drake_deep|DenLayout 增加骸骨、断层和喷口细节|巢口及飞行通路|
|主世界|rock_den、copper_tor|DenFeature 岩层纹理，CopperTor 弯折支洞及低出口|天然岩面、巢位和矿脉|
|主世界|elemental_roost|ElementalRoost 区分火山口、冰川和尖塔，远古型 IV 起|高地支撑和地下既有洞口|
|主世界|eastern_territory|EasternFeature 改凤凰树与玄武水下废墟，增加烛龙洞祠，V 起|树冠、源水和洞内飞行空间，其他领地没有对应建筑分支|
|下界|infernal_wilds · BONE、LAVA、BASIN|WildFeature 骨脊、岸台、裂口火山盆地|熔岩岸线及飞行空间|
|主世界|原版远古城市附加 ArchivePiece|ArchivePlan 八角厅、双回路、锻造区、书库与符文室|与原版模板的接口、四处书位和返程|
|末地|原版末地城附加 PalacePiece|PalacePlan 王宫八肋顶、拱桥、分工塔楼，III 起有条件附加。普通 CITY 分支仍仅布防|阶梯井避让原版城楼与船，登顶路径|
|深渊|AbyssScene、AbyssPlan|独立场景增加门廊、回廊、庭院及裂隙|进出、战斗、场景复用，须实际进入|

### 原版附属建筑逐类对照

`AdvancedAnnex.kind` 映射 19 种。II 起对匹配原版起点作三取一的确定性抽选，随后搜索周围区块。实际写入仍受 `AnnexPiece` 的单区块范围、引用数量、地基与水体检查限制。下表的主结构只提供附属建筑的挂接点。

|主结构|AnnexKind|新版 AnnexLayout 造型|
|---|---|---|
|五类村庄|GUILD|锻造会所|
|埋藏宝藏、搁浅沉船|QUAY|岸吊与码头|
|沉船|HULK|残帆船体|
|冷、暖海底废墟|DIVE|低池潜水庭|
|海底神殿|TIDE|环形上升水柱|
|雪屋|ICE|阶梯冰壳|
|沼泽小屋|COVEN|炼药釜房|
|沙漠神殿|SUN|砂岩阶台|
|丛林神庙|VINE|苔石祭台|
|古迹废墟|DIG|考古探坑|
|试炼密室|DRILL|铜饰训练坑|
|普通与恶地废弃矿井|MINE|矿坑及炉台|
|掠夺者前哨站|YARD|靶场|
|林地府邸|LODGE|藏书厅|
|普通、沙漠、丛林、山地、沼泽废弃传送门|RIFT|陆地裂门|
|海洋废弃传送门|DROWNED_RIFT|水下裂门|
|下界废弃传送门|ASH|灰烬裂门|
|堡垒遗迹|MINT|铸币间|
|下界化石|BONES|肋骨廊|

## 避让规则和遗漏风险

|交界面|现有保护|仍需排查|
|---|---|---|
|旧区块与新网格|完整生成过的区块通常不再运行生成步骤。DelvePiece 与 RealmPiece 存放 Carved，TrialSpire 为旧记录保留四层读取|改间距会移动候选。旧区块边界、已保存起点但尚未落块的跨区块建筑需要专测，未发现所有旧布局都有版本开关|
|大型结构之间|部分生成器在邻域查询其他候选，如 VoidNests 避让末地城、end_relics 和 astral_court，IllagerCity 按据点规模避让村庄等|检查候选可能让本可放置的建筑落选。各组没有通用互斥保证，只查起点区块也无法排除邻区块伸入的建筑|
|主世界小型地物|Waypoints 每 3×3 区块最多一候选，跳过 WayfarerRuin 的 6×6 候选。驿站与小站共用一次机会。渔夫筏站仅在适合的海面或河面尝试|大站落选后保留的候选位置可能仍为空。避让覆盖整区块的结构引用、已有方块实体等也会减少命中。试炼塔、龙巢等另算候选|
|下界与末地|Waypoints 每 4×4 区块最多一候选。末地避开 AetherCavern 候选，中心距原点至少 1050 格。IslandRuin 位于 8×8 内指定余数行或列，落在两者的候选空行或空列，中心距至少 1056 格|熔岩、狭窄岩棚、虚空都会淘汰候选。IslandRuin 需核对高处净空和台基与岛沿的连接|
|据点同名变体|19 类里有 8 类挑战。pavilion、press、loom、fungus、orchard、kiln、smokehouse、redoubt、siphon、reliquary、spire 共 11 种有紧凑布局。常规尝试失败后按区域与阶段选择小型补给或挑战，据点候选格交错分配，筏站只选其中一色|紧凑版与完整版共享类型和战利品表，统计不能分辨造型。地图只查已加载的区域，地图查无目标不能证明远处没有目标|
|其他自然场景|绿洲、玄武岩桥、野外通道及以太洞穴的生成实现沿用旧版。岩穴、树巢、矿脉与地表采集物分类处理|自然地貌未计入建筑重制。营火休整、交互提示、祭坛复战判定和野外遭遇也不单列为新建筑|

## 定向测量口径

入口为 `src/saveCheck/java/dev/theancientsouls/check/StructureSurvey55.java`。同一新世界预设、种子、采样宽度与阶段才可配对。默认种子 77113，启动参数 `-PverifySave=caves -Pranges -Psurvey55`，扩展窗口另加 `-Pwide55`。测试直接设置隔离世界的阶段数据，不模拟玩家开荒过程。

|输出|样本与计算|解释边界|
|---|---|---|
|TAS_STRUCTURE_FULL|阶段 I 的出生地十字与两条固定带。阶段 VI 的下界、末地、主世界分别请求区块 x、z 均为 192 至 199 的 8×8 区块的区域。记录已经加载的区块数 warm|elapsed_ms 从提交区块票到整批 FULL 可用，含调度和邻区块工作。不能当成结构生成独占耗时或纯新增每区块耗时|
|TAS_STRUCTURE_ROUTE|出生点四向各 128 格。两条固定路线从 (6144, −1280)、(1536, 5376) 向 +Z 各 512 格。横向范围 [−32,32)。只取主世界仍有模组战利品表且高度不低于同列去树叶阻挡高度减 12 的容器|按路线投影排序，与此前保留的同表容器三维距离 ≤16 格则合并。first 为首次投影，−1 表示未命中。longest 包括起止两端。多桶、地下入口和林间遮挡会影响解释，出生点四带有交叠|
|TAS_STRUCTURE_WAYPOINTS|按每个 FULL 样本中的战利品表、waypoint 类型和 waypoint_anchor 原坐标共同识别，含地下。挑战数取带守卫的类型。min_spacing 为任意两个挑战点最小水平距离，少于两点记 −1|repeats_lt64 数同类据点的近距离配对。距离先四舍五入。未统计旧地牢、首领巢和附属建筑的挑战数，无法据此计算全部战斗密度|
|TAS_STRUCTURE_WINDOW|阶段 I 主世界、III 与 VI 各三个常规维度，VI 加深渊。各阶段窗口起始区块 x 分别为 400、656、1040，z 均为 −448。边长默认 64 区块，wide55 为 128。rolls 按组累加候选，sampled 按区块去重，valid_starts 取真实有效的模组起点|仅请求 STRUCTURE_STARTS。starts_ms 汇总获取这些区块的调用耗时。跨阶段坐标不同，不能把差异只归于阶段。深渊场景不通过该注册表生成|
|间距与重叠|同一窗口内按起点包围盒中心计算水平距离并取整，nearest_p50 取最近邻序列的下中位数，repeats_lt128 按同一结构 ID 计对。overlap3d 为三维包围盒相交对数|不跨窗口，不含原版起点、原版附属部件、地物和专用场景。包围盒相交仍须检查实际方块。零相交也不能保证无冲突|

`Gallery55` 在隔离高空平台搭建代表样本。截图可供检查轮廓、入口和内部。当前 `CryptGallery` 选月墓和王陵，`AnnexViews` 选 GUILD、MINE、TIDE、QUAY、SUN、BONES，`WayfarerViews` 选温带整站和三种小站。未展示的分支、自然坡面、水深、邻接和可行走性均需另外验证。同类景观退出距离也应另用群系路线数据，不能从容器间距推导。
