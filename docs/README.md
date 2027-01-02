# WorldScribe 记录范围

WorldScribe 在服务端记录已发生的操作和实际变化。**只读操作不记录**。开箱查看、打开设置面板、预览配方、复制设置和查询历史都不会留下对应日志。

## 按原版和模组查找

| 分类 | 可以追查的内容 | 服务端审计组件 |
| --- | --- | --- |
| [Minecraft 原版](vanilla.md) | 方块放置、挖掘与交互，物品存取、合成和交易，实体放置与死亡，告示牌、指令、红石和环境破坏 | 主包 `worldscribe` |
| [机械动力 Create](create.md) | 调速、扳手、过滤器、设备配置、超级胶、移动结构、机器作业、车站和列车 | 主包 + `ws_create` |
| [Sable 移动空间](sable.md) | 船移动后查原格历史，按事发地点查找。另可记录装配、分裂、碰撞破坏和可选航迹 | 主包 + `ws_sable` 负责定位。船体事件还需 `ws_aeronautics` |
| [Simulated](simulated.md) | 方向盘、油门、铭牌、物理法杖、拆卸和合并 | 主包 + `ws_sable` + `ws_aeronautics` |
| [机械动力：航空学 Aeronautics](aeronautics.md) | 热空气、蒸汽和螺旋桨推力设置，以及船上各类操作的查询入口 | 主包 + `ws_sable` + `ws_aeronautics` |

当前版本适用于 Minecraft 1.21.1、NeoForge 21.1.269。普通服只需在服务端安装主包。表中列的是审计组件，模组本体与版本要求见 [Create](../compat/create/README.md)、[Sable](../compat/sable/README.md)、[航空学](../compat/aeronautics/README.md) 的安装说明。**船上调速**只需给主包加上 `ws_create` 和 `ws_sable`。前者记录设定变化，后者确定是哪艘船的哪一格。

## 怎么看一条记录

- **谁做的**　有直接证据时记玩家 UUID。机器作业可以由机器执行，来源不明时不会把附近玩家或物主填成执行者。按玩家筛选会漏掉没有明确玩家的记录。
- **发生了什么**　状态变化看前后值，物品增减看方向和数量，成功开始拖拽等动作只说明动作发生。取消、失败或同值设置不产生相应的变更记录。
- **在哪发生**　通常按目标格查。一次操作可以涉及多格或多个字段，按不同目标查到同一事件 ID 时只算一次。一次点击也可能触发多种事件，例如从箱中直接丢出物品会同时改变库存并生成掉落物。

## 管理员查询

默认允许真实服务端控制台和权限等级至少为 2 的在线玩家查询。游戏内输入 `/worldscribe` 打开可点击的菜单。服务端会发送命令树，玩家无需安装 WorldScribe。可用 Tab 补全子命令、在线玩家名、已注册类型、标签和当前加载的模组 ID。

### 用鼠标查点

输入 `/worldscribe inspect` 切换查点，或点击菜单里的「开启查点」。简写为 `/ws i`，若 `/ws` 已由其他模组注册，请使用完整命令。

| 操作 | 查看内容 |
| --- | --- |
| 左键点方块 | 放置和破坏，包括爆炸、活塞、火焰、Create 机械破坏和机械手作业、船体碰撞破坏 |
| 右键点方块 | 其余以该格方块为目标的变更，例如存取、开关门、告示牌编辑、设备调速 |
| 潜行并点击一个面 | 按所用按键查这个面外侧的相邻格。方块已被挖走时，可潜行左击脚下露出的顶面 |
| 点击「退出查点」或输入 `/worldscribe inspect off` | 恢复挖掘和使用方块。重新登录后默认关闭 |

查点只针对方块。模式开启时，服务端拦截普通挖掘、方块使用和手持物品使用。建议空手短按。客户端可能短暂显示挖掘动画，其他模组的独立按键、工具界面和自定义操作不在拦截范围内。实体、掉落物、指令、航迹等可用 `at` 或 `recent` 查询。

### 读懂聊天记录

- **从左到右**依次为玩家或来源、动作、对象或数值变化、相对时间。玩家名取自在线名单或服务器的 UUID 缓存，改名后可能显示新名字，缓存缺失时显示「未知玩家」。身份以 UUID 为准。没有执行者时可显示事件来源，不能据此推定操作人。
- **打开聊天并悬停**可看服务器时区的完整时间、执行者、事件 ID、提交方、类型和位置。[合并的容器存取](vanilla.md#连续存取如何合并)还会显示次数和持续时间。列表最多列出其中两项物品，`+N` 表示当前查询还匹配了同一事件的 N 项变化。
- **点击记录**可展开这次操作的可见明细，悬停在明细上查看方块属性、前后值和位置等信息。点击同维度的坐标可填入查询命令，船上格位会带上对应的定位方案和 UUID。每次显示最多 5 项明细。记录链接只对本次连接有效，保留最近 100 个链接。过期后可重新查询或使用 `show`。点击「下一页」继续最新查询，查看详情不会占用查询的翻页位置。

### 用命令筛选

查点使用命令所在维度。下表的坐标和玩家名是示例，尖括号中的内容需换成查询结果里的值。

| 想查什么 | 命令 |
| --- | --- |
| 这个坐标最近一小时的全部记录 | `/worldscribe at 11 64 12 from=1h` |
| 这个箱子有过哪些存取 | `/worldscribe at 11 64 12 type=worldscribe:container` |
| 某玩家最近破坏的方块 | `/worldscribe recent player=Alex type=worldscribe:block_break limit=10` |
| Create 设备的设置变动 | `/worldscribe recent source=create tag=worldscribe:block_setting` |
| 飞船装配 | `/worldscribe recent type=ws_aeronautics:assemble` |
| 继续同一查询 | `/worldscribe next` |
| 展开同一操作的全部明细 | `/worldscribe show <提交方> <事件ID>` |
| 检查审计服务、积压、拒绝和失败计数 | `/worldscribe status` |
| 显示完整计数、定位器和写入异常 | `/worldscribe status full` |

`type=` 用各页列出的完整事件类型，省略结果中的版本后缀 `@1`。`source=` 筛选操作所属的游戏模组。`show` 使用结果里的提交方，例如 Sable 的装配事件用 `source=sable` 搜索，用 `/worldscribe show ws_aeronautics <事件ID>` 展开。

多个筛选条件用空格分隔，需同时满足。`player=` 可传在线玩家名或完整 UUID。`from=` 和 `until=` 支持相对查询时刻的 `5min`、`1h`、`3d`，也支持 UTC 时间，例如 `from=2026-01-01T00:00:00Z until=2026-01-02T00:00:00Z`。范围包含起点、排除终点，翻页沿用首次查询的时间范围。默认每页 5 条，`limit=` 可选 1 到 20。控制台保留纯文本及完整状态输出。

## 控制记录范围

NeoForge 首次启动时会生成 `config/worldscribe-common.toml`。分包和[合包](../README.md#安装)共用同一套设置。修改对应节内的键，以 UTF-8 保存，重启服务端生效。旧的 properties 文件不再读取。默认开启原版记录。请检查启动日志与 `/worldscribe status full`，确认服务状态及定位器。

| TOML 节 | 配置项 | 默认值 | 作用 |
| --- | --- | --- | --- |
| `[capture]` | `placements`、`breaks` | 均为 `true` | 分别控制主包的放置和挖掘记录 |
| `[capture]` | `containerAggregationMs` | `1000` | 连续同向存取的合并窗口，单位毫秒，范围 0 到 60000。设为 `0` 关闭合并，保留每次有效存取 |
| `[capture]` | `disabledActions` | `[]` | 禁用其他原版类型，例如 `["worldscribe:fire_spread", "worldscribe:piston"]`。放置、挖掘和附属不受此项控制 |
| `[locations]` | `requiredResolvers` | `[]` | 移动空间服可指定必需的定位方案，详见 [Sable](sable.md) |
| `[locations]` | `recordWorldSample` | `false` | 在局部操作发生时额外保存当时的世界格。普通世界格不重复保存 |
| `[query]` | `permissionLevel` | `2` | 玩家查询权限等级 1 到 4 |
| `[query]` | `readDimensions` | `["*"]` | 可读维度，默认全部。可填 `["minecraft:overworld"]` 或用 `[]` 禁止查询历史，不影响采集 |
| `[storage]` | `databaseDirectory` | `"worldscribe"` | 存档相对目录或绝对目录。不会迁移原库，详见[运维手册](operations.md#数据库目录) |

记录先在内存中受理，再由后台写入所选目录的 `events.db`。查点或新发起的历史查询会提前提交相关的容器批次，等这些批次写入后返回结果。翻页、查看详情和 `status` 不会结束窗口。

刚操作完查不到时，检查 `/worldscribe status full` 的 `containerClicks`（还在合并的操作数）、`pending`（待写事件）和提交计数。过载时会整条拒绝并告警，强退可能丢失仍在合并或尚未提交的记录。停服备份时请保留整个目录，包括 `scope`、`events.db` 及其辅助文件。

默认每批最多 512 条，估算字节目标为 2 MiB，凑批最多等待 50 ms。日志出现 `Audit backlog rising` 时已有积压风险，恢复后仍需检查拒绝数。配置、容量估算和恢复步骤见[运维手册](operations.md)。

若发生重试、失败、结果不明或事件键冲突，`/worldscribe status full` 的 `writeProblems` 会按提交方分别显示本次开服以来的计数。仅有 `retries` 增长时，记录仍有可能成功提交。`lastOutcome` 显示最近一次最终异常，只有 `readDimensions = ["*"]` 时才附带 `lastEventId`。结果为 `UNKNOWN` 时先按原提交方和事件 ID 查历史。过载等受理前的拒绝单独计入 `rejected`。
