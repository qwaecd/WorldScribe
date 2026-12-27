# 机械动力：航空学 Aeronautics

[返回记录范围总览](README.md) · [构建与安装](../compat/aeronautics/README.md)

服务器安装 `worldscribe`、`ws_sable` 和 `ws_aeronautics` 后，可追查玩家实际改动的下列设置。点击设置面板、取消或再次选择相同数值都不产生变更记录。

| 操作 | 事件类型 | 记录的前后值 |
| --- | --- | --- |
| 调整可调燃烧器 | `ws_aeronautics:hot_air` | 热空气设定量，单位 m³ |
| 调整蒸汽喷口 | `ws_aeronautics:steam` | 蒸汽设定量，单位 m³ |
| 切换螺旋桨轴承推力方向 | `ws_aeronautics:thrust` | 顺时针旋转时为拉力 `aeronautics:pull_when_clockwise` 或推力 `aeronautics:push_when_clockwise` |

热空气和蒸汽按服务端应用动态步长和上限后的设定量记录。红石功率、锅炉效率或实际飞行速度的波动都不会写成玩家改动。用 `/worldscribe recent source=aeronautics` 查以上三类设置，用 `/worldscribe show ws_aeronautics <事件ID>` 看玩家、设备格位和前后值。

## 船上的其他操作去哪查

同一艘船上的改动可能来自不同模组。只筛选 `source=aeronautics` 会漏掉下列操作。

| 排查问题 | 记录归属 | 查询示例 |
| --- | --- | --- |
| 谁打了方向、调油门、改名、用法杖、拆船或合并船体 | [Simulated](simulated.md) | `/worldscribe recent source=simulated` |
| 何时装配、分裂、撞坏方块或产生航迹 | [Sable](sable.md) | `/worldscribe recent source=sable` |
| 谁改了船上的转速控制器或创造马达 | [Create](create.md)，需另装 `ws_create` | `/worldscribe recent source=create tag=worldscribe:block_setting` |
| 谁动过船上某一格的方块或箱子 | [原版](vanilla.md)与 [Sable 格位查询](sable.md) | `/worldscribe local ws_sable:plot_center_v1 <子空间UUID> -1 0 1` |

来源为 `aeronautics`、`simulated`、`sable` 的专用记录都由 `ws_aeronautics` 提交。只需要船上原版操作或 Create 调速记录时，可以省去这个附属。
