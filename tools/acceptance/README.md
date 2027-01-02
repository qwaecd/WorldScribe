# WorldScribe 测试工具

这里的工具只用于可丢弃的本机测试服。玩家脚本会在主世界原点附近覆盖方块和修改物品，夹具会执行取消、撤权、断开测试连接等操作。不要在已有玩家存档运行。夹具和测试客户端都不随主包发布。

## 正式包和 Mineflayer 客户端

验证完整航空学环境的单包安装时，运行 `.\gradlew.bat bundleJar` 和 `python tools/acceptance/verify_jar.py build/libs/worldscribe-1.0.0-bundle.jar`。校验脚本按 `-bundle.jar` 后缀检查三个内嵌附属和 SQLite。专服只装这一份审计 JAR 及对应游戏模组，检查四个审计 ID、`WorldScribe READY` 和 Sable 定位器。

1. 用 JDK 21 在项目根目录执行 `.\gradlew.bat build`。单元测试在根工程与 `:audit` 下分别运行，`compileConsumer` 只用正式主包编译消费方。另用 `python tools/acceptance/verify_jar.py build/libs/worldscribe-1.0.0.jar` 从独立临时目录检验契约、依赖和附属 JAR。
2. 在 `temp/validation/production` 用官方安装器安装 NeoForge 21.1.269 独立服。服务端遵循 Minecraft EULA。测试仅绑定 `127.0.0.1:28547`，关闭 RCON 与查询，离线测试客户端需要 `online-mode=false`、`enforce-secure-profile=false`。不得对外开放这个测试实例。
3. 使用 `level-type=minecraft:flat`、种子 23677、和平难度，关闭结构生成，视距和模拟距离均为 3，出生点保护半径设为 0。开服参数使用 `-Xms512M -Xmx2G` 与 `nogui`。确认日志显示监听地址为回环地址。
4. 项目根目录执行 `npm.cmd install --prefix temp/validation --ignore-scripts --no-audit --no-fund mineflayer@4.39.1`。启动 `player.cjs` 后等到 `READY`，在服务端控制台执行 `op AuditTester`。离线测试玩家名固定为 `AuditTester`，用于核对存档中的执行者。
5. 在玩家终端输入 `run` 准备平台，核对成功后输入 `quit`，服务端 `stop`。复制停服后的干净世界作为后续所有测试的起点。每次对比从这份副本恢复到新目录，配套使用相同的 `ops.json` 和配置。只有验证重启时继续使用上一轮存档。

在项目根目录按以下方式启动测试客户端。终端也接受以斜线开头的原版命令。

```powershell
$env:NODE_PATH = (Resolve-Path temp/validation/node_modules).Path
node tools/acceptance/player.cjs
```

夹具的构建及命令见[夹具说明](fixture/README.md)。取消操作用 `wsfixture AuditTester`。测试查询期间的撤权或断开连接时，分别用 `wsgate revoke AuditTester` 和 `wsgate disconnect AuditTester`，操作结束后恢复临时权限。

## 停服后的只读检查

以下脚本按各自的固定场景断言操作顺序、数量、位置及玩家身份。只用于匹配的隔离存档。运行前先保存停服，使用 `python tools/acceptance/<脚本名> --help` 查看参数。除特别注明外，路径参数为包含 `scope` 和 `events.db` 的审计目录。压测夹具按默认目录读取，请保留 `[storage]` 中的 `databaseDirectory = "worldscribe"`。

| 脚本 | 对应场景 |
| --- | --- |
| [check_history.py](check_history.py) | 原版方块和取消夹具。`--fixture` 选择夹具，`--runs` 指定轮数 |
| [check_p5.py](check_p5.py) | [独立附属示例](../../examples/p5/README.md)与模拟空间 |
| [check_c1.py](check_c1.py) | Create 调速、限幅和剪贴板 |
| [check_c2.py](check_c2.py) | Sable 原版操作，`--first-round` 仅查关闭采样的第一轮 |
| [check_c3.py](check_c3.py) | 船上调速，需传重启前的事件 ID。只适用 `ws_create` 和 `ws_sable` 的组合，不能混入船体事件 |
| [check_actions.py](check_actions.py) | `ws-actions` 操作记录 |
| [check_more.py](check_more.py) | `ws-more` 与 `ws-actions`，传入同时包含两个存档的上层目录 |

[layouts.py](layouts.py) 用合成数据比较存储布局，无需游戏存档。

## 审计核心与 SQLite

在仓库根目录用 JDK 21 运行。下列任务不启动游戏，不需要玩家存档。两项压力测试分开执行，避免相互抢占磁盘。

```powershell
.\gradlew.bat --version
.\gradlew.bat :test :audit:test
.\gradlew.bat :audit:p6Load
.\gradlew.bat :audit:p6Recovery
```

- [p6Load](p6/LoadProbe.java) 依次测试普通世界、局部坐标、局部坐标附事发地样本。单测一种用 `.\gradlew.bat :audit:p6Load --args="SAMPLED"`，可用空格指定顺序，例如 `--args="LOCAL GROUND"`。每种模式单独建库，先不限速写入 5 万条，再以每秒 1,000 条持续 30 秒和每秒 5,000 条突发 10 秒提交。输入每 10 ms 一组，按墙钟调度。预置吞吐包括冷启动影响。
- [数据生成器](p6/ProbeData.java) 以固定序列合成方块、机器和双端库存事件，平均每事件 1.25 条事实。位置用合成坐标，不模拟船体物理或任何模组实际采集。写入期间轮询七种首屏查询，每页 5 条。重开后按事件键、角色、事实、数值和样本逐条比对，确认仅明确拒绝的键缺失。
- 任一阶段发生拒绝、提交回执 p99 超过 250 ms、任一类首屏 p95 超过 100 ms、首屏样本不足或发压速率不足，负载任务以失败退出。提交耗时从调用 `trySubmit` 到收到回执，包含队列等待、写盘和回调调度。峰值堆和 WAL 为采样值。容量按库文件净增长线性外推，预留观测到的 WAL 大小，未含备份、临时文件和后续索引变化。
- [p6Recovery](p6/RecoveryProbe.java) 启动独立 JVM，通过管道在父进程保留受理和提交清单，仅强制结束自己创建的子进程。分别核对两档输入和事务中断，另测持锁时条数和字节限制、临时锁解除、正常排空与停服备份还原。只读和库满由 [StorageFaultTest](../../audit/src/test/java/cn/qwaecd/worldscribe/storage/sqlite/StorageFaultTest.java) 在临时写连接上以 SQLite 限制触发。

探针位于独立的 `p6` 源集，不打入模组。每次在 `temp/p6/` 下新建目录并保留数据库和 `metrics.txt`，三种模式合计建议留出至少 1 GiB。只重跑受影响的场景。实际报告、失败样本及复现细节保留在本机临时目录。

## P6-C 游戏内负载

[专服夹具](p6/game/GameProbe.java) 仅用于一次性 MC-Test 世界。按 [AGENTS.md](../../AGENTS.md) 核对实例和回环监听。先构建主包与三个附属，保留航空学工程解出的 Sable companion。将 Create 6.0.10-280、Sable 2.0.7、Create: Aeronautics 1.3.3（内含 Simulated 和 Offroad） 的 1.21.1 发布包按 [启动脚本](p6/game/run.gradle) 中的文件名放入 `temp/c3/`。客户端使用相同的三个发布包及主包，不加载夹具或附属。

```powershell
.\gradlew.bat --no-configuration-cache -I tools/acceptance/p6/game/build.gradle p6GameJar
.\gradlew.bat --no-configuration-cache --console=plain -I tools/acceptance/p6/game/run.gradle -Pp6Profile=local runMcTestServer > temp/p6c/local.log
```

1. 每组先备份测试服配置。在 `build/mctest-server/` 复制同一份未审计的超平坦测试存档，地表 Y=-61，存档名以 `ws-p6c-` 开头。核对 `level-name`，创造模式、出生保护 0、视距 7、模拟距离 5。禁止使用玩家世界。
2. 依次单独运行 `base`（无审计）、`local`（主包及三附属）、`sample`（同上并存事发地）。每次改用不同的日志文件。两组审计均在测试服 `config/worldscribe-common.toml` 的 `[locations]` 中指定 `requiredResolvers = ["ws_sable:plot_center_v1"]`，手动将 `recordWorldSample` 分别设为 `false`、`true`，轨迹关闭。可选 `grief` 组使用 GriefLogger 9.1.0、Knot 9.2.0、YAML Config 9.1.0、UI Lib 9.1.1。客户端也加载后三个前置，避免 Knot 注册表不同步。GriefLogger 默认库位于测试服配置目录，须使用独立空目录，比较前先核对其实际记录范围。
3. 用 MC-Test 连接并确认仅 Dev 在线、无 OP。将其传送到 `4.5 -60 6.5`，记录并关闭 doTileDrops 和 doMobSpawning。用 `mc_server_command` 执行 `p6game setup`，保存返回的船 UUID。等待 100 tick。让 Dev 手持石头，用 `mc_use_on` 点击 `4 -61 4` 顶面，再用 `mc_break_block` 挖去放好的石头。双端核对 `4 -60 4` 的空气、石头、空气三态。
4. 先执行 `p6game check` 核对空库存，再执行 `p6game start`。夹具在 Pre 回调内驱动投掷器的方块 tick，向木桶实际移入圆石。地面 200 组、Sable 船上 50 组，另有 16 个创造马达驱动的钻头自动破坏补入的玻璃。预热 100 tick，持续 600 tick 每刻 50 次，突发 200 tick 每刻 250 次，另留 40 tick 观察排空。审计组每 5 tick 异步并发查地面热点、船上热点、玩家稀疏格、下界同坐标空格及全时间段，页长 20。
5. 等待日志出现 `P6 END` 并核对 `p6game check` 的 85,000 次搬运和 720 次破坏。恢复游戏规则、断开测试玩家、确认空服并保存停服，检查关闭日志和工作区配置还原。按实际文件名和船 UUID 运行以下命令。

```powershell
python tools/acceptance/p6/game/report.py temp/p6c/local.log
python tools/acceptance/p6/game/verify.py build/mctest-server/ws-p6c-local $shipUuid
```

[统计脚本](p6/game/report.py) 使用原版逐 tick 耗时和实际墙钟间隔。投掷器耗时包含原版处理，队列和文件每 20 tick 采样。测试 Mixin 按受理时间将事件归入持续段或突发段，逐条计算受理至写入返回的延迟。`P6 L` 输出样本数和 p99 纳秒值，只有与该段受理数一致且无异常结果时才能用于判定。`P6 B` 沿用旧口径，按完成时间分组，以批内最老事件的等待时间按批大小加权，仅作为已完成批次的保守上界。

若第 940 tick 仍有积压，另看关服日志，缺少样本的阶段不能判为通过。[停服核验](p6/game/verify.py) 默认要求零缺失，开启世界样本时加 `--sample`。过载时可用 `--rejected 投掷器拒绝数 钻头拒绝数` 按停服分来源计数核对已受理部分，该轮仍记为负载未达标。

## MC-Test 专服控制台

启动、隔离与收尾按 [AGENTS.md](../../AGENTS.md) 执行。本节使用根工程 `runClient` 与 `runMcTestServer`，不需要前面的 Mineflayer、夹具或 OP。审计查询要从真实控制台输入。用 Gradle 启动专服时，可将下面的内容保存到本地 `temp/c3/console.gradle`，执行 `.\gradlew.bat --no-configuration-cache --console=plain -I temp/c3/console.gradle runMcTestServer` 将标准输入传给游戏进程。MC-Test 的命令代理只用于布置场景和读取状态。

```groovy
gradle.beforeProject { p ->
    if (p == p.rootProject) {
        p.afterEvaluate {
            p.tasks.named('runMcTestServer').configure { standardInput = System.in }
        }
    }
}
```
