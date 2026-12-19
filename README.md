# 女仆矿业 · Maid Mining 0.3.5

作者 归汐（Guixi）　·　MIT　·　Minecraft 1.21.1　·　NeoForge 21.1.265　·　Java 21

本源码对应发布整理版。升级及玩法见 [更新与安装](更新与安装.md)，各版本修复、复现条件及测试结果见 [问题清单](问题清单.md)。

## 从源码构建

1. 解压到独立目录，准备 JDK 21、Gradle 8.10.2。源码使用系统安装的 Gradle。首次解析插件及 NeoForge 依赖时需要联网，已有缓存可以使用 `--offline`。
2. 将车万女仆 1.5.3 的 NeoForge 1.21.1 版 JAR 放进 `libs/`。该目录只需这一个依赖。请自行获取前置，源码包不分发第三方 JAR。
3. 在包含 `settings.gradle.kts` 的目录运行 `gradle clean build --console=plain`，安装文件为 `build/libs/maidmining-0.3.5.jar`。正式构建不要带测试参数。

发布版使用可重复的归档顺序和固定的 ZIP 条目时间。JAR 包含根目录下的 LICENSE，模组图标指向包内实际资源路径，已移除无对应项目的反馈网址。游戏逻辑与先前的 v0.3.5 相同。

## 独立 GameTest 服务端

在独立测试目录中执行，勿放入正式存档。两批测试顺序运行，避免其他场景生成的矿石进入自主找矿范围。正式构建不包含测试类、场地模板或观察工具。

| 命令 | 用途 |
|---|---|
| `gradle -Pintegration runGameTestServer --console=plain` | 原有 45 项回归 |
| `gradle -Pintegration -Precheck runGameTestServer --console=plain` | 新增 18 项回归 |
| `gradle -Pintegration -Pobservations runGameTestServer --console=plain` | 在 18 项上增加 4 项复核场景，共 22 项 |

常规命令使用 `run-gametest/`，测试 Promaid 时把它的 1.3.4.1 JAR 放入该目录的 `mods/`。首次运行 GameTest 需要补齐运行资产和 DevLaunch。只构建过发布包的机器可能尚未缓存这些依赖。

### Windows 离线复核

测试记录采用 `tests-local/Run-Offline.ps1`，需要已缓存的 NeoForge 21.1.265 userdev、游戏资产、运行依赖及已配置的 JDK 21。脚本核对本地 userdev 的 config.json，再由 ModDevGradle 准备参数和类路径，通过 BootstrapLauncher 启动隔离服务端。若 Gradle 不在 PATH 中，添加 `-Gradle "Gradle 的 bin/gradle.bat 完整路径"`。

```powershell
./tests-local/Run-Offline.ps1
./tests-local/Run-Offline.ps1 -Observations
./tests-local/Run-Offline.ps1 -WithPromaid
./tests-local/Run-Offline.ps1 -WithPromaid -Observations
```

该脚本使用两个工作目录。基础组为 `run-gametest/`。加装组为 `run-promaid/`，需提前将 Promaid 放在 `run-promaid/mods/`。只想执行新增 18 项时把 `-Observations` 改为 `-Recheck`。

## 如何读测试记录

- `tests-local/results/base.txt` 为基础组原有测试。加装组的 `promaid.txt` 保留首次失败，`promaid-repeat.txt` 为相同代码与断言的重跑结果。可对照 `RETURN_START` 与 `RETURN_LAND`。
- `recheck-base.txt`、`recheck-promaid.txt` 为两组新增回归和补充场景。每份共 22 项。其中 18 条 `RECHECK` 有回归断言。另有 3 个观察场景记录解绑、沙子被消耗、垫脚块残留，完成仅表示运行成功。第 4 项对照在有无支撑的两种地形下检查存点和落点。
- `src/gametest` 包含主要测试与场地模板。`tests-local/observations` 为额外复核代码。所有日志均为摘录。

## 主要代码

| 文件 | 功能 |
|---|---|
| `ai/MineBehavior.java` | 采矿进度、目标认领、开挖保护、召回及安全落点 |
| `world/AutoReturn.java`、`world/StationAssign.java` | 返程记录、站点归属及换绑 |
| `bauble/BadgeBauble.java`、`item/MiningGoheiItem.java` | 工牌和御币派工 |
| `ai/OreHunter.java`、`ai/OreTunnel.java`、`ai/PlacedTracker.java` | 扫矿、隧道和临时搭建 |
| `StationStorage.java`、`Smelting.java` | 卸货、补给、炉子与燃料 |
| `menu/StationMenu.java`、`client/StationScreen.java` | 站点指令和界面 |

源码根路径为 `src/main/java/com/gzx/maidmining/`。排查导航、回站和跳过目标时，可在测试实例 `config/maidmining-common.toml` 开启 `debugLogs` 后重启。
