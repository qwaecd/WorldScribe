# Sable 移动空间与船体记录

[返回记录范围总览](README.md) · [定位附属安装](../compat/sable/README.md) · [航空学附属安装](../compat/aeronautics/README.md)

**只想在船开走后查到原来的操作，装主包和 `ws_sable` 就够了。** 定位附属为已有的方块记录提供稳定格位，自身不写入移动、旋转或装拆事件。船体事件由 `ws_aeronautics` 另行提供。

## 船移动后如何查同一格

能直接点到船上方块时，输入 `/worldscribe inspect on`，左键查放置与破坏，右键查设备调节或容器存取。结果标题里的「局部」表示船内格位。悬停可看子空间 UUID，点击局部坐标即可把完整的 `local` 查询填入聊天框。查询历史不会写入航迹。

地面方块按维度和世界坐标定位。船上方块按父维度、定位方案 `ws_sable:plot_center_v1`、子空间 UUID 和相对存储区域中心的整数坐标定位。一个子空间内，移动、旋转、改名和质心变化都不会改变这个格位。换一艘船复用同一存储区域，新的 UUID 有独立历史。

假设一名玩家在甲地把船上的转速控制器从 16 调到 64 RPM，随后船开到乙地。安装 [Create 附属](create.md) 后，这次调速可以从船上同一格查到。移动不产生第二条调速记录。若调速时开启了事发地采样，还能按甲地查到原记录，按乙地查不到这次调速。

| 手头的信息 | 在原父维度执行的查询 |
| --- | --- |
| 已加载船体上实际命中的存储格 | `/worldscribe at 20481031 128 20481033` |
| 记录里的子空间 UUID 和局部坐标，即使船已卸载或拆除 | `/worldscribe local ws_sable:plot_center_v1 <子空间UUID> -1 0 1` |
| 当时的世界坐标，只查地面记录和具有该格样本的局部记录 | `/worldscribe incident -205 -60 257` |

上述坐标仅作示例。船在画面中占据的世界格可能同时有地面方块，不能直接用它替代 `at` 所需的存储格。可先用 `/worldscribe recent` 按玩家或类型找事件，展开后读取 UUID 和局部坐标。

## 定位与事发地采样

需要船上定位的服建议在 `config/worldscribe-common.toml` 中编辑以下设置。普通服保留默认配置即可。

```toml
[locations]
requiredResolvers = ["ws_sable:plot_center_v1"]
recordWorldSample = false
```

- `requiredResolvers` 是字符串数组，可列出多个方案。漏装必需解析器会暂停**全服实时方块定位，包括地面**。仍可用 `local` 查询已保存的历史。若未设为必需且漏装附属，主包可能把船的存储格当作地面格。用 `/worldscribe status full` 查看 `resolvers`、`missing` 和 `locationProblems`。
- 附属正常工作时，单个存储格所属的子空间未加载或归属不明，只影响需要解析该格的操作。查点不会强制加载区块。
- `recordWorldSample = true` 只在后续操作发生时，额外保存目标格中心当时所在的世界格。投影失败仍保留局部格位。不开启就没有这份额外位置数据，切换配置也不补写历史。

## 船体事件

以下事件需要额外安装 [航空学操作附属](aeronautics.md)。用 `/worldscribe recent source=sable` 查询，用 `/worldscribe show ws_aeronautics <事件ID>` 展开。

| 操作 | 事件类型 | 记录条件和内容 |
| --- | --- | --- |
| 装配 | `ws_aeronautics:assemble` | 世界格实际迁入新子空间，记录原世界格和船上目标格 |
| 分裂 | `ws_aeronautics:split` | 从已有子空间装配出新子空间，记录两端的 UUID 和局部格 |
| 碰撞破坏 | `ws_aeronautics:impact` | Sable 易碎方块碰撞处理中，目标方块种类确实改变。保留前后方块状态，能识别碰撞方船体时另记其身份和位置 |
| 航迹采样 | `ws_aeronautics:trail` | 默认关闭。开启时记录同一子空间两次观察的时间、前后世界格和 UUID，按终点格查找 |

装配和分裂只核实一个确实搬走的方块，优先选随船迁移的装配器。两端可查到同一事件，船体上的每个方块和历史不会被逐一复制。自动分裂、指令装配等没有明确玩家发起者时仍可记录迁移。反方向的[拆卸和合并](simulated.md)使用 `source=simulated`。

单纯碰撞、同种方块只改变属性、自定义破坏路径或直接删除子空间都不属于上述碰撞破坏记录。不会把驾驶者自动认作破坏者。

## 可选航迹的频率和成本

`config/ws_aeronautics-server.toml` 中的 `trailIntervalSeconds=0` 默认不扫描船体。它与主包的 `recordWorldSample` 相互独立。

开启时填 1 到 86400 的整数，每秒按 20 个游戏刻换算。例如填 `30`，每 600 个游戏刻读取一次已加载船体的局部原点格中心。**每个间隔每个子空间最多写一条**，只有两次观察落在同维度不同世界格时才写。首次观察、原格未变、跨维度和无效位置均不写。采样时已卸载的船会失去上一次的比较基准。

两次采样之间经过的格子、实际路线、驾驶者和完整姿态都无法据此还原。
