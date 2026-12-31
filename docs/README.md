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

当前版本适用于 Minecraft 1.21.1、NeoForge 21.1.268。普通服只需在服务端安装主包。表中列的是审计组件，模组本体与版本要求见 [Create](../compat/create/README.md)、[Sable](../compat/sable/README.md)、[航空学](../compat/aeronautics/README.md) 的安装说明。**船上调速**只需给主包加上 `ws_create` 和 `ws_sable`。前者记录设定变化，后者确定是哪艘船的哪一格。

## 怎么看一条记录

- **谁做的**　有直接证据时记玩家 UUID。机器作业可以由机器执行，来源不明时不会把附近玩家或物主填成执行者。按玩家筛选会漏掉没有明确玩家的记录。
- **发生了什么**　状态变化看前后值，物品增减看方向和数量，成功开始拖拽等动作只说明动作发生。取消、失败或同值设置不产生相应的变更记录。
- **在哪发生**　通常按目标格查。一次操作可以涉及多格或多个字段，按不同目标查到同一事件 ID 时只算一次。一次点击也可能触发多种事件，例如从箱中直接丢出物品会同时改变库存并生成掉落物。

## 管理员查询

默认允许真实服务端控制台和权限等级至少为 2 的在线玩家查询。查点使用命令所在维度。下表的坐标和玩家名是示例，尖括号中的内容需换成查询结果里的值。

| 想查什么 | 命令 |
| --- | --- |
| 这个箱子有过哪些存取 | `/worldscribe at 11 64 12 type=worldscribe:container` |
| 某玩家最近破坏的方块 | `/worldscribe recent player=Alex type=worldscribe:block_break limit=10` |
| Create 设备的设置变动 | `/worldscribe recent source=create tag=worldscribe:block_setting` |
| 飞船装配 | `/worldscribe recent type=ws_aeronautics:assemble` |
| 继续同一查询 | `/worldscribe next` |
| 展开同一操作的全部明细 | `/worldscribe show <提交方> <事件ID>` |
| 检查审计服务、积压、拒绝和失败计数 | `/worldscribe status` |

`type=` 用各页列出的完整事件类型，省略结果中的版本后缀 `@1`。`source=` 筛选操作所属的游戏模组。`show` 使用结果里的提交方，例如 Sable 的装配事件用 `source=sable` 搜索，用 `/worldscribe show ws_aeronautics <事件ID>` 展开。

多个筛选条件用空格分隔，需同时满足。`player=` 可传在线玩家名或完整 UUID。时间用 UTC，例如 `from=2026-01-01T00:00:00Z until=2026-01-02T00:00:00Z` 包含起点、排除终点。默认每页 5 条，`limit=` 可选 1 到 20。

## 控制记录范围

主包配置在 `config/worldscribe.properties`，以 UTF-8 保存，重启生效。缺省时开启原版记录。未知配置项或格式错误可能使审计服务无法启动，请检查启动日志与 `/worldscribe status`。

| 配置项 | 默认值 | 作用 |
| --- | --- | --- |
| `placements`、`breaks` | 均为 `true` | 分别控制主包的放置和挖掘记录 |
| `disabledActions` | 空 | 关闭指定的其他原版类型，例如 `disabledActions=worldscribe:fire_spread,worldscribe:piston`。放置、挖掘和附属不受此项控制 |
| `requiredResolvers` | 空 | 移动空间服可指定必需的定位方案，详见 [Sable](sable.md) |
| `recordWorldSample` | `false` | 在局部操作发生时额外保存当时的世界格。普通世界格不重复保存 |
| `permissionLevel`、`readDimensions` | `2`、`*` | 查询权限等级 1 到 4，可读维度默认为全部，也可填写逗号分隔的完整维度键 |

记录先在内存中受理，再由后台写入存档的 `worldscribe/` 目录。刚操作完查不到时，先看 `status` 的 `pending` 和提交计数。过载时会整条拒绝并告警，进程被强制终止可能丢失尚未提交的记录。停服备份时请保留整个目录，包括 `scope`、`events.db` 及其辅助文件。

默认每批最多 512 条，估算字节目标为 2 MiB，凑批最多等待 50 ms。日志出现 `Audit backlog rising` 时已有积压风险，恢复后仍需检查拒绝数。配置、容量估算和恢复步骤见[运维手册](operations.md)。

若发生重试、失败、结果不明或事件键冲突，`/worldscribe status` 的 `writeProblems` 会按提交方分别显示本次开服以来的计数。仅有 `retries` 增长时，记录仍有可能成功提交。`lastOutcome` 显示最近一次最终异常，只有 `readDimensions=*` 时才附带 `lastEventId`。结果为 `UNKNOWN` 时先按原提交方和事件 ID 查历史。过载等受理前的拒绝单独计入 `rejected`。
