# 归航贸易

《你好，新蒸程！》的个人搜获物、行程结算和三商店模组。目标环境为 Minecraft 1.21.1、NeoForge 21.1.264 和 Java 21。

本仓库只在本机管理归航贸易。每一阶段从最新的 `develop` 建立任务分支和独立工作树。完成测试和审计后先合入本地 `develop`，验证集成结果再合入本地 `main`。仓库不设远程。整合包、运行库、实际存档、玩家信息、构建缓存与发布包均留在版本库之外。

## 当前可用功能

0.4.0-dev.1 提供模组入口、内置目录和只读试算。阵亡与安全撤离都结束当趟行程，货物可按原价回收。确认回收时才发放 G 和对应颜色的记忆。开发包尚未监听真实开箱和死亡事件，也没有读写玩家账户、发货或添加背包按钮。

- [九阶段开发计划与审计记录](docs/greytrade-plan.md)
- [玩法、目录与验收条件](docs/steam-grey-trade.md)
- [三店试算](outputs/steam-181/grey-trade/三店试用.html)与[探索手册](outputs/steam-181/grey-trade-v2/归航贸易·搜获物与经济.html)

## 编译与检查

在本仓库根目录或任务工作树根目录使用 Windows PowerShell。需要 Python 3.11 以上、支持 `--release 21` 的 JDK、原始新蒸程 V1.8 服务端归档和 Windows x64 的 Zulu 21.0.13.1 运行时 ZIP。脚本默认读取用户下载目录的原包和上层工作区的朋友包运行时，可用 `--server` 及 `--runtime` 指定两份归档。二者均按固定 SHA-256 校验。服务端归档按 ZIP 读取，不运行自解压程序。

```powershell
python -X utf8 -B build.py
python -X utf8 -B build.py --smoke
```

一般构建核对四份 TSV 与市场目录，使用 NeoForge 补丁类和同版 Minecraft 重映射库编译。测试直接从生成的 JAR 载入规则。输出位于 `outputs/steam-181/greytrade-mod/`，附带 SHA-256。只核对页面与经济数据时，另需 NumPy 和 Node.js 22 以上。

```powershell
python -X utf8 -B checks/grey_trade_v2/release.py
python -X utf8 -B checks/grey_trade/verify.py
python -X utf8 -B checks/grey_trade/bundle.py
```

## 隔离验证

`--smoke` 额外使用原包已有的许可文件、加载参数和运行库，只在回环地址启动临时空世界。测试服只装本次构建，执行下列命令后正常保存退出，日志保留在 `build/`。没有可用的原包许可配置时不启动。

| 管理命令 | 预期结果 |
|---|---|
| `/greytrade status` | 显示目录、掉落版本及八项计数 |
| `/greytrade preview extract` | 高精度主轴、航空黑匣子和绝密军事档案合计 1,136 G，三色记忆各 1 点 |
| `/greytrade preview death` | 与安全撤离相同 |

命令要求权限等级 2。试算使用临时货单，不接收玩家指定的金额，也不写入存档。此版本仅用于隔离验证，请勿加入正式服或朋友包。
