# 原版物品操作审计

本页描述主包在 Minecraft 1.21.1、NeoForge 21.1.268 上的[采集入口](../../src/main/java/cn/qwaecd/worldscribe/capture/items)与补测方法。空点、查看、打开和关闭容器没有物品事件，也不把开箱期间其他玩家或漏斗的操作算到查看者名下。

范围参考 [CoreProtect 的物品操作分类](https://github.com/PlayPro/CoreProtect/blob/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/model/item/ItemTransactionActions.java)、[容器采集](https://github.com/PlayPro/CoreProtect/blob/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/listener/player/ContainerCapture.java)和[结果槽处理](https://github.com/PlayPro/CoreProtect/blob/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/listener/player/InventoryResultClick.java)。实现使用 NeoForge 事件和权威服务端调用，不读取客户端申报的槽位变化。

## 字段与边界

下表中的类型均以 `worldscribe:` 开头。执行者取直接操作的在线玩家 UUID，排除假玩家和旁观者。各物品用注册名标识。

| 类型 | 有效凭据与位置 | 数量含义 |
|---|---|---|
| `container` | 通过服务端校验的一次菜单点击，比较各真实容器槽位前后值。双箱区分实际左右箱格，末影箱记打开的箱格并标为 `personal`，实体货箱和坐骑记实体 UUID | `STOCK` 正数为存入，负数为取出。相同目标和物品变体合计净量 |
| `drop` | 玩家主动抛出，NeoForge 取消流程结束且掉落物已加入世界。记掉落物 UUID 和生成位置 | `HANDLED` 负数为抛出的数量 |
| `pickup` | NeoForge 确认捡起时，以原堆叠数扣除剩余量。记地面物品实体 UUID 和拾取位置 | `HANDLED` 正数为实际拾取数量 |
| `armor_stand` | `swapItem` 成功且装备有变化。记盔甲架 UUID、装备槽和前后物品 | 装备状态变化，空槽为 `ABSENT` |
| `item_frame` | 普通或荧光展示框放入、旋转、取下物品。只处理操作后仍存在的展示框 | `display` 记前后物品，`rotation` 记 0 至 7 的档位 |
| `craft` | 玩家背包 2×2 或工作台 3×3 的结果槽实际取出，且合成格确有净消耗。按玩家所在格或工作台格记录 | `HANDLED` 的 `result` 为取出的数量，`input` 为原料格净变化，正数可能为返还容器 |
| `trade` | 原版商人结果槽实际取出，且付款槽实减。记商人 UUID 及位置 | `HANDLED` 的 `input` 为实际支付变化，`result` 为实际拿取量 |

- `HANDLED` 只描述该操作处理的数量，不能据此推定玩家背包最后增减了多少。直接从容器槽按 Q 丢出时，库存减少与掉落实体产生分属两个观察目标，不应相加。实体可能在合并物品时更换身份。
- Shift 批量合成或交易时，每个成功回调分别核实输入和输出。一次点击只提交一条对应的结果事件。选择配方、预览、放入交易材料、因无空间失败都不会记成合成或交易。
- 比较同一操作中的物品时包含完整组件差异。普通物品无变体标记，只有损伤值时保留 `damage`。其他带组件物品仅提供本次操作内的随机变体标记，不能用于跨事件识别。不会保存书本正文、改名内容或嵌套背包的完整 NBT。
- 覆盖标准菜单中能确定归属的物品槽。暂不覆盖纯虚拟网络仓库、自定义槽位接口、超过 512 个槽位的菜单、跨 tick 退款、自动搬运和被动死亡散落。非普通菜单的多模组回调仍需按实际整合包验证。没有额外的逐 tick 背包扫描。

## 复核方法

按 [AGENTS.md](../../AGENTS.md) 在独立测试世界操作。定向运行 `.\gradlew.bat :test --tests "cn.qwaecd.worldscribe.capture.items.*"`，覆盖净量、变体、重复操作、双箱分摊、部分拾取、合成与交易的实收数量、SQLite 提交与投影查询。

以下为可复现的游戏内检查步骤。每步核实玩家、容器服务端数据及已打开的客户端槽位。等待 `/worldscribe status` 中待提交归零，按位置或事件类型查询，必要时用 `/worldscribe show worldscribe <事件ID>` 展开全部事实。

1. 在木桶中准备五颗钻石。非 OP 生存玩家只打开、查看、关闭，预期无新增。再次打开，取走五颗再放回，按该格查询应有 `-5`、`+5` 两条，不会因关箱时库存相同而相互抵消。
2. 双箱左半格只留四个铁锭空位，右半格留足空间。Shift 放入三十个铁锭，预期左右半格按实值分别增加四个与二十六个，按两格查询得到同一事件键。
3. 主动丢出一组物品，再让仅剩一个同类叠加空位的玩家拾取。地面实体只减少一个时，拾取事件只能记一个。取消丢弃、取消拾取、满背包拒收时均无对应事件。
4. 穿戴或取下盔甲架头盔，核对 `head`。在展示框内放入物品、转一格、取下，预期依次为物品、角度、物品变化。
5. 放两块橡木原木到玩家合成格，预览无记录，Shift 拿取八块木板。展开 `craft` 应显示原木减少两个、木板取出八个。用商人双原料交易核对 `trade` 两种付款实值和商品数量，切换报价时应无新增。
