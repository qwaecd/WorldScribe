# WorldScribe P0 至 P4 与 C3 验收

这里的工具只用于可丢弃的本机测试服。玩家脚本会在主世界原点附近覆盖方块和修改物品，夹具会执行取消、撤权、断开测试连接等操作。不要在已有玩家存档运行。夹具和测试客户端都不随主包发布。

## P0 至 P4 准备环境

1. 用 JDK 21 在项目根目录执行 `.\gradlew.bat build`。单元测试在根工程与 `:audit` 下分别运行，`compileConsumer` 只用正式主包编译消费方。另用 `python tools/acceptance/verify_jar.py build/libs/worldscribe-1.0.0.jar` 从独立临时目录检验契约、依赖和附属 JAR。
2. 在 `temp/validation/production` 用官方安装器安装 NeoForge 21.1.268 独立服。服务端遵循 Minecraft EULA。测试仅绑定 `127.0.0.1:28547`，关闭 RCON 与查询，离线测试客户端需要 `online-mode=false`、`enforce-secure-profile=false`。不得对外开放这个测试实例。
3. 使用 `level-type=minecraft:flat`、种子 23677、和平难度，关闭结构生成，视距和模拟距离均为 3，出生点保护半径设为 0。开服参数使用 `-Xms512M -Xmx2G` 与 `nogui`。确认日志显示监听地址为回环地址。
4. 项目根目录执行 `npm.cmd install --prefix temp/validation --ignore-scripts --no-audit --no-fund mineflayer@4.39.1`。启动 `player.cjs` 后等到 `READY`，在服务端控制台执行 `op AuditTester`。测试玩家使用离线 UUID `907d09e9-22af-3d54-860c-f06460b51434`。
5. 在玩家终端输入 `run` 准备平台，核对成功后输入 `quit`，服务端 `stop`。复制停服后的干净世界作为后续所有测试的起点。每次对比从这份副本恢复到新目录，配套使用相同的 `ops.json` 和配置。只有验证重启时继续使用上一轮存档。

在项目根目录按以下方式启动测试客户端。终端也接受以斜线开头的原版命令。

```powershell
$env:NODE_PATH = (Resolve-Path temp/validation/node_modules).Path
node tools/acceptance/player.cjs
```

## P0 至 P4 对照步骤

| 组合 | 操作与通过条件 |
|---|---|
| 无审计 | 等待服务端就绪，预热至少 10 秒。控制台 `tick query` 保存最近 100 tick 分位数，同时记录进程内存、CPU 和采样范围。客户端输入 `run` 等到 `PASS` |
| 只装主包 | 同一套客户端步骤。生存在 `1 65 -2` 放置并挖掉泥土，创造在 `-1 65 -2` 放置并打破玻璃，再在 `0 65 -2` 放一扇门。5 条事件、6 条事实、0 条投影样本。下半门和上半门 `0 66 -2` 返回同一事件键 |
| 只装测试夹具 | 按[夹具说明](fixture/README.md)执行一轮。核对操作返回值、世界实值和 tick。夹具可以不安装 WorldScribe 独立运行 `wsfixture` |
| 主包及夹具 | 从干净副本开始。执行 `wsfixture AuditTester`，等提交后查点并检查数据库。可临时把 `batchWaitMs` 设为 5000，再次执行后立刻输入 `worldscribe status` 和 `stop`。确认关服前有积压，关服后待提交数为零。重启查原事件 |
| 权限变化 | 先用玩家查一条已知记录，在控制台执行 `wsgate revoke AuditTester`。夹具以玩家身份发起查询，同一回调内撤权。玩家端不应收到这页内容，再次输入查询被拒绝。恢复 OP 后用 `wsgate disconnect AuditTester` 验证断开连接，也不得投递到新连接 |
| 无法打开历史库 | 只在停服后的单独副本中将 SQLite `user_version` 改为不支持的版本，例如 99。开服应告警，`worldscribe status` 显示不可用，查询不返回历史，原库版本和内容保持不变 |

`check_history.py` 以只读方式按操作顺序、玩家 UUID、动作、事件键、坐标、真实前后值核对指定的独立测试库。示例中的两个库均各运行了三轮。按实际执行次数调整 `--runs`，验证过程中不要混入其他操作。

```powershell
python tools/acceptance/check_history.py temp/validation/production/audit-world/worldscribe --runs 3
python tools/acceptance/check_history.py temp/validation/production/fixture-world/worldscribe --fixture --runs 3
python tools/acceptance/layouts.py
```

最后一项只比较两种逻辑布局在相同合成数据上的写入行数、库页和查询计划。实际 SQLite JDBC 的外键、回滚、幂等、迁移、权限和索引由 `:audit:test` 另验。

## C3

本场景验证 [Create 调速](../../compat/create/README.md)与 [Sable 定位](../../compat/sable/README.md)在航空学环境组合使用。[版本、校验值与验收结果](../../AUDIT_ACCEPTANCE.md#c3)

### 环境与测试船

遵循 [AGENTS.md](../../AGENTS.md)。两端加载生产版本的 Create、Sable、Simulated、Aeronautics 和 Offroad 完整包，MC-Test 任务已提供主包。仅专服加入已验收的 `ws_create` 与 `ws_sable`。可以把额外的 JAR 放入各自隔离的测试 `mods`，先排除重复加载。确认控制台注册两个附属，`worldscribe status` 中解析器为 `ws_sable:plot_center_v1`。

本节使用根工程 `runClient` 与 `runMcTestServer`，不需要前面的 Mineflayer、夹具或 OP。审计查询要从真实控制台输入。用 Gradle 启动专服时，可将下面的内容保存到本地 `temp/c3/console.gradle`，执行 `.\gradlew.bat --no-configuration-cache --console=plain -I temp/c3/console.gradle runMcTestServer` 将标准输入传给游戏进程。MC-Test 的命令代理只用于布置场景和读取状态。

```groovy
gradle.beforeProject { p ->
    if (p == p.rootProject) {
        p.afterEvaluate {
            p.tasks.named('runMcTestServer').configure { standardInput = System.in }
        }
    }
}
```

使用新的主世界超平坦存档，顶层草方块在 Y = −61，和平难度，关闭出生保护。保留 Create 默认上限 256。配置 `requiredResolvers=ws_sable:plot_center_v1`、`recordWorldSample=false`。各轮在玩家登录前用 `/sable paused true` 固定测试姿态。离开后恢复原物理运行状态再保存停服。仅暂停 Sable 物理，保持服务端游戏 tick 正常推进。

用 `mc_server_command` 布置场景。以下坐标以 Dev 为例。确认已连接的玩家为非 OP、生存模式、空手。先传送并等区块加载，再执行其余命令。

```text
tp Dev -240.5 -60 227.5 180 0
fill -242 -60 218 -238 -60 224 minecraft:spruce_planks
setblock -241 -59 224 create:rotation_speed_controller[axis=x]
setblock -239 -59 224 create:rotation_speed_controller[axis=x]
setblock -240 -59 224 simulated:physics_assembler[face=floor,facing=south]
fill -242 -59 221 -242 -57 221 minecraft:oak_log
fill -238 -59 221 -238 -57 221 minecraft:oak_log
fill -242 -56 218 -238 -54 224 aeronautics:red_envelope hollow
fill -242 -55 218 -238 -55 224 aeronautics:white_envelope replace aeronautics:red_envelope
setblock -240 -56 221 aeronautics:adjustable_burner
sable assemble area -242 -60 218 -238 -54 224
```

预期装配为一个子空间。核实气囊、燃烧器、物理装配器和两台控制器都在同一个 plot。两台控制器的局部格分别为 `(1,1,6)`、`(3,1,6)`。两端 `ScrollValue` 应均为 16。用准星命中的实际存储格减去对应局部偏移得到本次 plot 原点。以下以 `U` 代替实际子空间 UUID，可从有权限的观察者执行 `/sable info @v` 或从服务端只读探针获取。

### 两轮调速

1. **关闭采样**。在甲地瞄准第一台的南面调速区 `(-240.5,-58.3125,224.99)`。用 `mc_player` 看准星实际命中格，用 `mc_server_block` 和 `mc_block(source="client")` 核对属性及 NBT。用 `mc_keybind` 按住 `use`，等到 `ValueSettingsScreen`，用 `mc_hover` 选正向 64 RPM，截图核对后用 `mc_click` 右键确认，释放 `use` 并核实已退出设置界面。GUI 为 427 × 240 时该档位在 `(150,125)` 附近。双端复查第一台 64、第二台 16。
2. 用真实控制台查询 `worldscribe status`。等 `pending=0`，核对 `committed` 只增加 1。按存储格执行 `worldscribe at <x> <y> <z> source=create tag=worldscribe:block_setting`，保存事件 ID，执行 `worldscribe show ws_create <ID>` 核对玩家 UUID、局部格和 16 → 64 RPM。装配、移动与重启都不应增加事件。
3. 将船移到乙地，指令见下表。用 `mc_player` 和 `mc_server_players` 核对玩家实际站位，在客户端准星和服务端射线重新命中同一存储格后查点。大幅平移后玩家可能偏离站位，必要时等水平速度归零再传送回观察点，不能重复调速。复查两端状态及原事件。断开、确认无人、保存停服。保持采样配置，重启同一存档，玩家重连后再瞄准同格。检查 `at` 与 `worldscribe local ws_sable:plot_center_v1 U 1 1 6` 都返回刚才的唯一事件。按甲、乙地查询 `worldscribe incident <x> <y> <z>` 均不命中。停服后运行下方脚本，不传 `--sampled-id`。
4. **开启采样**。设 `recordWorldSample=true`，重启原存档，把同一艘船复位到甲地。这次站在 `(-238.5,-60,227.5)`，瞄准第二台 `(-238.5,-58.3125,224.99)`。确认第二台原有历史为空，重复前述玩家调速、移动、停服及重启。用 `worldscribe local ws_sable:plot_center_v1 U 3 1 6` 查到第二条唯一事件，按甲地命中同一 ID，乙地无匹配。第一条仍无样本。

| 布置 | 甲地 | 乙地 |
|---|---|---|
| `sable physics rotation U set axis 0 1 0 <角度>` | 0 | 90 |
| `sable physics translation U set <位置>` | `-239.5 -56.84225267379685 221.6925133690238` | `-204.3074866309762 -56.84225267379685 249.5` |
| 第一台的世界格 | `(-241,-59,224)` | `(-202,-59,250)` |
| 第二台的世界格 | `(-239,-59,224)` | `(-202,-59,248)` |
| 观察第一台的站位 | `(-240.5,-60,227.5)` | `(-198.5,-60,250.5)` |
| 观察第二台的站位 | `(-238.5,-60,227.5)` | `(-198.5,-60,248.5)` |

表中平移参数按本场景的支点计算。更换船体、载荷或配置后，应独立核对姿态、原存储格中心的投影和实际射线。复位船时先设旋转，再设平移。两轮都保持同一存档和船的 UUID。最后确认无人、停服、还原测试配置，使用玩家和船的 UUID 及重启前记下的事件 ID 只读核对。

```powershell
python tools/acceptance/check_c3.py "存档/worldscribe" "玩家UUID" "子空间UUID" "第一条ID" --sampled-id "第二条ID"
```
