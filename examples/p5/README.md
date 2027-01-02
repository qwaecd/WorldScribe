# 用独立附属接入一个方块

先看 [NoteAudit.java](p5_notes/NoteAudit.java)。这是一个完整的设置附属，依赖 WorldScribe 和提供完成事件的测试模组。实际接入时把 `Applied` 换成目标模组中可确认操作已生效的回调。只拿到右键、请求值或取消标志时，先找到服务端执行结果。

## 最小接入

1. 在自己的 NeoForge 工程中编译引用 WorldScribe 主 JAR 和目标模组，运行时各安装一份。依赖声明见 [neoforge.mods.toml](p5_notes/neoforge.mods.toml)。附属只导入 `cn.qwaecd.worldscribe.api` 和 `cn.qwaecd.worldscribe.api.neoforge`，不要打包宿主类。
2. 在模组构造函数里调用一次 `WorldScribeApi.attach(bus, self)`。用附属自己的模组 ID 作为类型命名空间。`forMod` 指明操作来源。
3. 在服务端完成回调中匹配方块，用同一属性的实际前后值调用 `changed`。可以传现存的方块实体，也可以传 `ServerLevel` 和 `BlockPos`。操作 ID、玩家 UUID、方块注册键、格位、事件时间和设置标签由宿主补齐。

```java
var fields = WorldScribeApi.attach(bus, self).forMod("p5_target");
var note = fields.intSetting("p5_notes:note", "音高", "半音");
NeoForge.EVENT_BUS.addListener((Applied e) -> {
    if (e.before.is(Blocks.NOTE_BLOCK) && e.after.is(Blocks.NOTE_BLOCK)) {
        note.changed(e.player, e.player.serverLevel(), e.pos,
                e.before.getValue(NOTE), e.after.getValue(NOTE));
    }
});
```

`booleanSetting` 和 `keySetting` 的实例如 [ControlAudit.java](p5_controls/ControlAudit.java)。模式键使用稳定的命名空间键，例如 `minecraft:compare`。相同值返回 `Unchanged` 并跳过定位。真人入口会拒绝假玩家。`Accepted` 只承诺内存受理，异步提交完成后再查。需要回执时用 `changed(player, level, pos, before, after, observer)`。回调在后台执行，不能直接访问游戏对象。

## 机器、搬运和空间

[MachineAudit.java](p5_controls/MachineAudit.java) 演示 `use` 复用内置破坏类型和 `define` 声明搬运。`onReady` 时用 `session.audit().bind(type)`，按服务器分别保留写入器，`onClosing` 时解除绑定。附属会话默认只写。测试专用的 [Probes.java](p5_controls/Probes.java) 还会故意在关闭后提交一条探针，日志应显示 `CLOSED`。实际接入不用复制探针。

通用入口由作者决定执行者和证据。用 `WorldScribeApi.capture` 在归属仍可信时冻结目标。真实设备若移除方块后无法再识别空间，应在破坏前取快照，确认移除后才提交。两端库存都已核实才可用 `Draft.move`，将实际数量和两个快照各自的 `worldSample()` 一起传入。解析任一端失败时放弃整次提交。

[TestSpaces.java](p5_spaces/TestSpaces.java) 独立注册格位解析器。普通方块附属不用引用它。`NotApplicable` 表示确定不属于该空间，归属不明返回 `Unresolved`。`Local` 给出稳定实例、局部整数格和可选投影函数。只有开启采样的写入才可能调用投影，投影失败保留主位置。解析器应避免加载区块。

## 独立构建

需要 Python 3、JDK 21 和 NeoForge 21.1.269 开发类路径。构建器只用 JDK 和 Python 标准库，不读取主项目源码或 Gradle 子项目。下列命令在本仓库根目录使用已生成的开发依赖。也可单独复制此目录，把四个参数改成绝对路径。开发类路径文件每行给出一个平台依赖 JAR 的绝对路径。

```powershell
.\gradlew.bat --version
.\gradlew.bat jar writeServerLegacyClasspath
python examples/p5/build.py build/libs/worldscribe-1.0.0.jar build/moddev/artifacts/neoforge-21.1.269.jar build/moddev/serverLegacyClasspath.txt temp/p5/demo
```

可以在输出目录后追加模块名分批构建，例如先 `p5_target p5_notes`，随后 `p5_controls` 和 `p5_spaces`。后两种方块接入共用同一个 `p5_target.jar`，空间解析器只依赖主包和平台。构建器检查附属字节码的 WorldScribe 引用并打印各包 SHA-256。

## 隔离演示

**仅限一次性测试世界。** 测试模组会接管平台上的部分交互，包括移除东侧石头和移动桶内物品。MC-Test 专服由类路径提供主包，`build/mctest-server/mods/` 只放示例 JAR。按 [AGENTS.md](../../AGENTS.md) 隔离实例、配置和存档。不要在已有玩家世界使用。

在主世界 `y=63` 铺设小平台，普通玩家主手留空，在够得到的位置右击下表中的方块。交互方块的 `y` 均为 64。控制台使用 `/worldscribe status` 检查本次新增提交及 `pending=0`。用 `/worldscribe at 2 64 2 player=Dev tag=worldscribe:block_setting` 查点，玩家名按实替换。

| 安装与操作 | 预期 |
|---|---|
| `p5_target` 和 `p5_notes`，在 `(2,64,2)` 右击初始音高为 3 的音符盒 | 音高变化显示半音、操作者和前后值 |
| 加装 `p5_controls`，依次右击 `(4,64,2)` 的未通电地面拉杆和 `(0,64,2)` 的普通比较器 | 开关记录布尔值，比较模式记录稳定键 |
| 在 `[capture]` 中配置 `breaks = false`，右击 `(0,64,-2)` 的钻石块，东侧紧邻石头 | 石头被移除，机器复用 `worldscribe:block_break` |
| 右击 `(2,64,-2)` 的铜块，东侧两个桶的槽 0 分别存 12 个铁锭和空栈 | 两端显示同一个事件 ID，变化为 −12、+12，日志收到 `COMMITTED` |
| 恢复 `breaks = true`，加装 `p5_spaces`，设 `[locations]` 中的 `requiredResolvers = ["p5_spaces:grid_v1"]`。在 `(1,63,2)` 放金块，再调 `(2,64,2)` 音符盒 | `alpha (1,0,0)` 有新记录，默认无样本 |
| 普通玩家在 `(-1,64,1)` 放置并挖掉泥土 | 两条原版操作的位置均为 `deck (0,0,0)` |
| 在 `config/worldscribe-common.toml` 的 `[locations]` 中设 `recordWorldSample = true`，重启后再调一次。恢复两个桶的初始内容并再次搬运 | 音高变化额外保存当时世界格。货舱投影和地面终点重合，`incident 4 64 -2` 只展示该搬运一次 |
| 在 `(7,64,2)`、`(8,64,2)`、`(9,64,2)` 分别操作初始音高为 8 的音符盒 | 归属不明、重复认领均拒绝，投影异常仅缺样本 |
| 把金块移到 `(5,63,4)`，音符盒移到 `(5,64,5)`，重启 | 夹具模拟旋转 90°，`at 5 64 5` 找回两次局部变化，`incident 2 64 2` 只合并地面历史与有样本的变化 |
| 保留 `[locations]` 中的 `requiredResolvers = ["p5_spaces:grid_v1"]` 并卸载空间附属，再调新位置的音符盒 | 游戏内音高变为 7，实时定位暂停，`local p5_spaces:grid_v1 alpha 1 0 0` 仍能查到两条旧记录 |

`requiredResolvers` 作用于整台服务器。确认没有特殊坐标时才移除此配置。真实模组的接入范围见[原版与模组分类](../../docs/README.md)。

要复现整套断言，用新存档按表格顺序各做一次。用控制台布置平台、方块和库存，移动时用 `clone … replace move`，仅玩家触发受测操作。最后移除全部示例和必需方案配置，重启后再查一次 `local`。正常停服后从主仓库执行 `python tools/acceptance/check_p5.py build/mctest-server/<世界名>/worldscribe`。脚本以只读方式核对 11 个事件、13 条明细和 2 条样本，默认匹配离线测试玩家 `Dev`，其他测试玩家可传 `--player <UUID>`。
