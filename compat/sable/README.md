# WorldScribe · Sable 移动空间定位

独立 NeoForge 附属 `ws_sable` 注册 `ws_sable:plot_center_v1`。安装后，已有的原版方块采集和现场查点自动使用相同的解析规则。位置取自实际存储格，身份由父维度、子空间 UUID 和相对 plot 中心的整数偏移确定。质心、船名和世界位置改变都不影响格位。新 UUID 拥有自己的历史。[设计与边界](../../AUDIT_SABLE_COMPAT.md) · [专服验收记录](../../AUDIT_ACCEPTANCE.md#c2)

## 构建与部署

在仓库根目录用 JDK 21 执行。已有 P5 主包时可略过 `jar`，或用 `-PworldscribeJar=绝对路径` 指定主包。

```powershell
.\gradlew.bat --version
.\gradlew.bat jar
.\gradlew.bat -p compat/sable build generatePomFileForAddonPublication generateMetadataFileForAddonPublication
```

- 在 Minecraft 1.21.1、NeoForge 21.1.268 两端安装生产版 `sable-neoforge-1.21.1-2.0.5.jar`。Sable 完整包内嵌 Companion 1.6.0、Rapier 和 Veil，不再单独安装。
- 在专服安装 [P5 主包](../../AUDIT_ACCEPTANCE.md#c1)及 `compat/sable/build/libs/worldscribe-sable-0.1.0.jar`。本附属无需装在客户端。C2 无需 Create 或航空学。主包单独构建及安装均不依赖 Sable。
- 在需要移动空间审计的服将以下两项合入 `config/worldscribe.properties`。已有必需解析器时用逗号追加。配置在开服时读取。

```properties
requiredResolvers=ws_sable:plot_center_v1
recordWorldSample=false
```

检查启动注册列表中的 `ws_sable` 和 `WorldScribe READY`，再用 `/worldscribe status` 核对 `resolvers`、`missing`、`locationProblems`。若漏装附属且未配置必需方案，主包无法识别 Sable 存储格。配置后缺失必需方案会停用全服实时方块定位，包括地面。已加载附属时，单个 plot 归属不明只拒绝受影响的操作。普通服无需上述配置。

## 查点

由真实控制台或有权限玩家在原父维度查询。示例 UUID 用实际值替换。

| 场景 | 命令 |
|---|---|
| 已知实际命中格的存储坐标 | `/worldscribe at 20481031 128 20481033` |
| 船已加载，已知 UUID 和局部偏移 | `/execute centered_in_sub_level <UUID> run worldscribe at ~-1 ~ ~1` |
| 船已卸载、拆除或解析器被移除 | `/worldscribe local ws_sable:plot_center_v1 <UUID> -1 0 1` |
| 按操作当时的世界地点查找 | `/worldscribe incident -205 -60 257` |

`at` 需要原始存储格。父世界中看见的坐标可能同时对应地面和多个结构。将 `recordWorldSample` 设为 `true` 后，后续操作才会记录事发时方块中心落入的世界格，供 `incident` 与地面记录合并查询。查点和船的移动都不会补写历史。

## 复现两轮 MC-Test

按照 [AGENTS.md](../../AGENTS.md) 使用独立的主世界超平坦测试服，地面顶层为 Y = −61，关闭出生保护。根项目的 MC-Test 运行环境已加载主包。两端仅为本次运行补入 Sable 完整 JAR，专服再加本附属。可使用独立测试目录中的 `mods`，不要重复加载主包。记录原难度和 Sable 物理暂停状态，临时设为和平、`/sable paused true`。保持普通玩家生存模式、非 OP。操作前后用 `mc_server_block` 和 `mc_block(source="client")` 比对实际格位。每次传送后等加载稳定，再用 `mc_player` 检查位置及准星。

1. **关闭采样**。玩家 Dev 传送到 `-243.5 -60 224.5 -90 16`。用服务端命令把 `-240 -60 223` 至 `-238 -60 225` 填为石头，最东最北角 `-238 -60 223` 改为金块。用 `/sable assemble area -240 -60 223 -238 -60 225` 装配。通过 `/sable info @v`（有权限的观察者）或检查服务器子空间记录取得 UUID。新存档第一个 plot 的原点为 `O=(20481032,128,20481032)`，实际测试须核对，不能将示例原点写入解析器。
2. 玩家持泥土，确认命中 `O+(0,0,1)` 的石头西面，用 `mc_use_on` 传入这个**存储格**与 `west`，预期 `O+(-1,0,1)` 从空气变为泥土。由控制台在 `pending=0` 后查询 `at`、`local` 和 `show`，记录事件键。
3. 用 `/sable physics rotation <UUID> set axis 0 1 0 90` 和 `/sable physics translation <UUID> set -204.5 -59.5 255.5` 移动平台。将玩家传送到 `-204.4 -60 260.5 180 20.5`。确认仍命中原泥土格、原事件键不变。用 `mc_break_block` 挖掉它并确认两端变为空气。若物理重心不同，按实际格中心调整站位。
4. 将玩家传到 `800.5 -60 800.5`，无强加载时等待 `/sable info <UUID>` 找不到实例。此时 `at` 应提示无法定位，`local` 可读前两条记录。返回原站位并复查。恢复物理状态，断开客户端，确认专服无人后保存停服。此时可用下方脚本加 `--first-round` 验证无样本。
5. **开启采样**。在同一存档重启，重新暂停物理。核对原点、UUID、两条旧记录，准星重新对准石头的局部西面，重复放置。按世界格 `(-205,-60,257)` 查询 `incident`，只应命中新放置。把旋转角设为 0，平移到 `-188.25 -59.5 235.25`，将玩家传送到 `-193.25 -60 235.35 -90 20.5`。确认新地点 `(-191,-60,235)` 查不到刚才的放置。玩家再次挖掉泥土，此地只应命中新破坏。
6. 另装配一个平台，检查同一偏移没有串入旧记录。在这个临时存档中移除原测试平台，重建平台复用空槽。检查新 UUID、同一存储格的空历史与原 UUID 的四条历史。恢复测试设置，保存停服后按实际玩家和原实例 UUID 只读核对。

```powershell
python tools/acceptance/check_c2.py build/mctest-server/ws-c2-205/worldscribe 380df991-f603-344c-a090-369bad2a924a 9d7c799e-c128-47a6-8c50-9ba2b4582213
```

脚本按上述四次操作和固定场景检查。变换的输入是原存储格中心。若改变平台材料、载荷、姿态或放置位置，需要根据独立测得的姿态重新推算预期样本。
