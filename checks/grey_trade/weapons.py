"""静态战斗参数与人工分档。每行依次为档级、裸枪价、同档 ID 和用途。"""
# 无命名空间为 tacz；+ 为 create_armorer；同一行的两个 ID 分别出售。
GUN_ROWS = """
3 36 taurus943 开局箱同款，廉价补枪
3 60 glock_17,m9a4 17发，基础无穿甲
3 72 1001:m1911,1001:m1911_a 7发短程活塞，首段仅8格
3 84 m1911 近距11点，7发需精打
3 96 +pistol_revolver_torque 近距18点，4发慢射，任务可领
2 128 rhino357 25格首段，30%穿甲
2 144 p320 12发弹匣与高频半自动
2 156 hk_mk23 单发12点，模式脚本另测
2 168 cz75 16发全自动，单发较低
2 180 b93r 三连发，受点射间隔约束
2 204 deagle_golden 9发中口径，兼顾容量
1 256 deagle 近距16点，重型副武器
1 284 timeless50 同伤害，8发与较长首段
1 300 lonetrail 45格首段，单发后重装
1 336 +pistol_auto_stress 960转速档，单发7点
1 640 taurus500 40点与50%穿甲，5发
3 96 db_short 双发贴身自卫
3 116 db_long 双发，首段延长至16格
3 128 +shotgun_db_stone 双发36点，续战受限
2 176 +shotgun_pump_bearing 4发，首段10格
2 200 m870 5发，首段18格
2 252 m1014 6发半自动，单发40点
1 368 1001:m870,1001:m870_a 贴脸48点与75%穿甲，5格即衰减
1 400 aa12 8发全自动，基础无穿甲
1 448 spas_12 首段64点，另有低伤模式
3 152 uzi 20发，低成本全自动
3 184 hk_mp5a5 30发，易补给
2 256 ump45 9点，首段30格
2 320 +smg_auto_crank 30发，首段30格，使用气动弹
1 456 vector45 1200转速档，弹匣仅20发
1 504 p90 50发与70%穿甲
3 80 springfield1873 近距35点，单装填且原配方仅3铁加原木
3 180 +sniper_semi_clockwork 8发中速，首段60格
3 216 +sniper_semi_m1 8发半自动，首段伤害14点
2 300 kar98 26点与40%穿甲，需拉栓
2 336 m700 24点与50%穿甲，首段48格
2 600 ai_awp,1001:ai_awp,1001:ai_awp_a 42点与60%穿甲，80格首段，需拉栓
1 1200 m95 75点与75%穿甲，5发慢速拉栓
1 1320 m107 首段50点，10发，空仓换弹5.25秒
3 168 sks_tactical 10发半自动，首段55格
3 208 m16a4 远程点射，非全自动
3 224 m4a1 30发，25格首段
3 240 scar_l,1001:scar_l,1001:scar_l_a 轻型全自动，常规穿甲
3 248 type_81 自动穿甲20%，半自动另有加成
3 260 aug 30发与25%穿甲
2 296 ak47,1001:mk18,1001:mk18_a 近距9点，25%穿甲
2 308 g36k 45格衰减阈值，穿甲20%
2 324 m16a1 首段8.5点，20发
2 336 +rifle_assult_crane 脱壳弹，10发与30%穿甲
2 352 +rifle_assult_roller 小弹匣，连射加速脚本
2 376 qbz_95 25格与40%穿甲
2 400 hk416d 高频射击，基础穿甲20%
1 476 qbz_191 40格与40%穿甲
1 504 spr15hb 15发，二连发或半自动11点
1 536 fn_fal 半自动13点，自动11点
1 560 hk_g3 半自动12点，自动10点
1 600 scar_h,1001:scar_h,1001:scar_h_a 14点与50%穿甲，20发
1 636 mk14 首段60格，半自动16点，自动11点
3 352 rpk 40发，单发10点
3 408 m249 75发，单发7点
2 624 +mg_platemag_flywheel 50发与13点单发
2 756 fn_evolys 75发与40%穿甲
1 1920 minigun 背包供弹，高射速和热量约束
3 448 m320 单发榴弹，爆炸半径6格
2 680 +gl_revolver_devastator 8发榴弹，半径4格，可连续控场
2 780 rpg7 单发爆炸120，配置允许破坏方块
1 1440 +cannon_40mm_salamander 直击200与70%穿甲，空仓换弹4.5秒
"""
# 每批弹药数量和 G 价格
AMMO = {
 "22wmr":(32,12), "9mm":(30,24), "45acp":(24,32), "357mag":(18,40),
 "50ae":(12,48), "500mag":(8,56), "12g":(12,84), "57x28":(36,56),
 "556x45":(30,44), "58x42":(30,48), "762x39":(30,52), "308":(30,76),
 "30_06":(12,36), "338":(6,44), "45_70":(12,48), "792x57":(12,24),
 "50bmg":(5,128), "40mm":(3,72), "rpg_rocket":(2,144),
 "+40mmhe":(2,180), "+gas_pistol_ammo":(30,20), "+rbapb":(16,24),
 "+slap":(30,28), "+gernade":(4,44)
}
# 非 TaCZ 的单兵装备。两件喷雾器归入工具，不占枪种档位。
EXT = {
 "potato_cannon":(3,104), "sand_cannon":(3,344), "chorus_cannon":(2,648),
 "portableflamelauncher":(2,720), "portableantitankrocketlauncher":(2,800),
 "portable_rpg_item":(2,820), "portableantiairmissilelauncher":(1,1280),
 "antitankmissilelauncherportable":(1,1360), "portable_saclo_smissilelauncher":(1,1520)
}
def full(name):
    if name.startswith("+"):
        return "create_armorer:"+name[1:]
    return name if ":" in name else "tacz:"+name

def weapons(source, extra):
    rates={}
    for row in GUN_ROWS.strip().splitlines():
        tier, price, names, note = row.split(maxsplit=3)
        for name in names.split(","):
            key=full(name)
            assert key not in rates
            rates[key]=(int(tier),int(price),note)
    guns=[]
    for g in source["guns"]:
        tier, price, note = rates.pop(g["id"])
        item={k:g[k] for k in ("id","name","type","ammo","near_damage","rpm","capacity","armor_ignore","pellets","modes","explosion","headshot","bolt")}
        guns.append(dict(item,tier=tier,price=price,note=note,
                         first=g["falloff"][0]["distance"] if g["falloff"] else None,
                         reload=g["reload"].get("cooldown",{}).get("empty")))
    assert not rates
    ammo=[]
    charges={full(k):v for k,v in AMMO.items()}
    for a in source["ammo"]:
        count,price=charges.pop(a["id"])
        assert 0<count<=a["stack_size"]
        ammo.append(dict(id=a["id"],name=a["name"],count=count,price=price))
    assert not charges
    extended=[]
    for g in extra["non_tacz"]:
        code=g["id"].split(":")[1]
        if code in EXT:
            tier,price=EXT[code]
            extended.append(dict(id=g["id"],name=g["name"],type="rpg",tier=tier,price=price,
                                 parts=g["parts"],status="待实测"))
    return guns, ammo, extended
