# 归航贸易

《你好，新蒸程！》的个人搜获物、行程结算和三商店模组。目标环境为 Minecraft 1.21.1、NeoForge 21.1.264 和 Java 21。

本仓库只在本机管理归航贸易。每一阶段从最新的 `develop` 建立任务分支和独立工作树。完成测试和审计后先合入本地 `develop`，验证集成结果再合入本地 `main`。仓库不设远程。整合包、运行库、实际存档、玩家信息、构建缓存与发布包均留在版本库之外。

## 当前可用功能

0.4.0-dev.2 提供内置目录、只读试算和世界账本。阵亡与安全撤离都结束当趟行程，货物可按原价回收。确认回收时才发放 G 和对应颜色的记忆。开发包尚未监听真实开箱和死亡事件，没有开放游戏内交易、发货或背包按钮。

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

`--smoke` 额外使用原包已有的许可文件、加载参数和运行库，只在回环地址启动临时空世界。测试服只装本次构建，用合成订单执行下列命令，保存退出后从导出副本恢复并重开同一世界，日志保留在 `build/`。没有可用的原包许可配置时不启动。

| 管理命令 | 预期结果 |
|---|---|
| `/greytrade ledger` | 显示世界账本标识、账户数、订单数和待核数，或提示停用 |
| `/greytrade status` | 显示目录、掉落版本及八项计数 |
| `/greytrade preview extract` | 高精度主轴、航空黑匣子和绝密军事档案合计 1,136 G，三色记忆各 1 点 |
| `/greytrade preview death` | 与安全撤离相同 |

命令要求权限等级 2。试算使用临时货单，不接收玩家指定的金额，也不写入存档。此版本仅用于隔离验证，请勿加入正式服或朋友包。

## 世界账本和停服恢复

世界根目录的 `greytrade.head` 保存最后一次提交的 SHA-256。子目录 `greytrade/` 中的 `orders.tsv` 和 `backup.tsv` 是同一提交的双份日志。首次启动仅在目录和摘要均不存在时建账。三者应随整个世界一起备份。不要单独删除或跨世界替换。整套文件同时丢失或一起回滚无法仅凭账本检测。

GT1 首行为格式与世界标识。每行依次记录玩家、请求、账户预期修订、操作及参数、目录版本、权重版本、行程号、发放明细、变动前后余额（G、紫、金、红）。每次成功修订加一。按玩家和预记请求查找 reserve 行，没有对应 confirm 的即为待核。预记不增加图鉴或可用余额。重放用原抽取点核对目录，不消耗随机数。未知格式、无法验证的原价、记录冲突或残留临时文件都会停用账本，保留现场。当前只支持 0.4 和 0.2 的组合。目录演进前须保留历史版本或实现迁移。

停服后先完整留存原世界。下列命令要求目标目录尚不存在，路径仅为隔离副本示例。

```powershell
python -X utf8 -B ledger_copy.py .\world .\export
python -X utf8 -B ledger_copy.py .\world .\recovered --archive .\export
```

工具按原世界摘要寻找可用副本，允许剔除尚未提交的最后一行。摘要损坏或仅有过期备份时停止，不能据此推定未支付。将恢复目录中的账本目录与摘要成套放入停服的世界副本，旧目录和临时文件另存。隔离启动后核对诊断、订单与余额，再决定是否使用。导出含 UUID，勿提交或外发。

当前每次提交完整重写两份日志并强制刷盘，最后原子替换摘要。单份上限 64 MiB，不自动裁剪历史。适用于单进程持有世界锁的隔离验证，大规模首开前需评估延迟、容量和归档策略。
