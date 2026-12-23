"""《新蒸程》双店首版数值。金额按整批计，武器为裸枪。"""
from pathlib import Path

HERE = Path(__file__).resolve().parent
PACKAGED = HERE.name == "source" and (HERE.parent/"data/attachment_source.json").is_file()
OUT = HERE.parent if PACKAGED else HERE.parents[1]/"outputs/steam-181/grey-trade"
DATA = OUT/"data"
TYPES = dict(zip("pistol shotgun smg sniper rifle mg rpg".split(),
                 "手枪 霰弹枪 冲锋枪 狙击枪 步枪 机枪 重型武器".split(), strict=True))
PERMIT = 300
COSTS = [
    [(0,0),(96,3),(256,10)],
    [(96,3),(192,7),(384,16)],
    [(144,5),(256,10),(448,20)],
    [(192,7),(320,14),(576,26)],
    [(256,10),(384,16),(640,30)],
    [(320,14),(512,22),(768,36)],
    [(384,16),(640,30),(1024,48)],
]
LEVELS = [dict(type=t,tier=3-i,iron=iron,diamond=d,permits=int(iron>0))
          for t,row in zip(TYPES,COSTS,strict=True) for i,(iron,d) in enumerate(row)]
def write_costs():
    rows=[list(LEVELS[0])] + [list(r.values()) for r in LEVELS]
    (DATA/"membership.tsv").write_text("".join("\t".join(map(str,row))+"\n" for row in rows),encoding="utf8",newline="")

# 商品 ID、中文名、批量、批价、用途。默认命名空间为 minecraft。
SUPPLY = {
"矿石":[
 ("iron_ingot","铁锭",8,32,"造枪、铁板、会员"),
 ("copper_ingot","铜锭",12,48,"弹壳与流体管道"),
 ("create:zinc_ingot","锌锭",2,56,"黄铜与安山合金"),
 ("gold_ingot","金锭",2,128,"精密构件与高级枪"),
 ("diamond","钻石",1,160,"会员与高阶枪"),
 ("lapis_lazuli","青金石",12,36,"步枪与特殊弹"),
 ("redstone","红石粉",16,32,"电路与玫瑰石英"),
 ("amethyst_shard","紫水晶碎片",8,40,"光学与枪械"),
 ("coal","煤炭",16,32,"冶炼与蒸汽动力")],
"工厂":[
 ("andesite","安山岩",32,24,"安山合金基材"),
 ("create:andesite_alloy","安山合金",8,40,"传动与早期设备"),
 ("create:brass_ingot","黄铜锭",4,64,"精密机械与枪包"),
 ("create:iron_sheet","铁板",8,40,"螺旋桨轴承与电子管"),
 ("create:copper_sheet","铜板",8,40,"流体设备"),
 ("create:brass_sheet","黄铜板",4,72,"物流组件"),
 ("create:shaft","传动杆",16,28,"产线延伸"),
 ("create:cogwheel","齿轮",8,32,"调速与传动"),
 ("create:polished_rose_quartz","磨制玫瑰石英",2,56,"电子管与枪包"),
 ("create:electron_tube","电子管",2,64,"自动化控制"),
 ("create:precision_mechanism","精密构件",1,112,"后期机械与枪包"),
 ("create:sturdy_sheet","坚固板",2,96,"铁路与耐热机械")],
"航运":[
 ("oak_log","橡木原木",16,32,"船体与枪托"),
 ("white_wool","白色羊毛",16,40,"风帆与装饰"),
 ("glass","玻璃",16,20,"舷窗与温室"),
 ("slime_ball","黏液球",8,48,"黏合与装配"),
 ("leather","皮革",8,48,"飞行护目镜与装备"),
 ("dried_kelp","干海带",12,24,"制作两条传送带"),
 ("create:white_sail","风帆",8,36,"风车、合成对称风帆"),
 ("aeronautics:wooden_propeller","木制螺旋桨",4,56,"推进阵列"),
 ("aeronautics:propeller_bearing","螺旋桨轴承",1,48,"飞行器推进"),
 ("create:track","列车轨道",32,64,"路网延伸")],
"军需":[
 ("gunpowder","火药",8,32,"全部 24 种枪包弹药"),
 ("paper","纸",32,20,"图纸与包装"),
 ("string","线",16,24,"布料与弓具"),
 ("createbigcannons:cast_iron_ingot","铸铁锭",4,40,"火炮铸造"),
 ("createbigcannons:steel_ingot","钢锭",4,80,"重型炮件"),
 ("createbigcannons:guncotton","火棉",4,64,"火炮发射药")],
"异界":[
 ("quartz","下界石英",8,48,"电子管与高端枪"),
 ("glowstone_dust","荧石粉",8,48,"照明与酿造"),
 ("soul_sand","灵魂沙",8,48,"培育与水电梯"),
 ("nether_wart","下界疣",4,72,"酿造起步"),
 ("magma_cream","岩浆膏",4,72,"抗火药水"),
 ("blaze_rod","烈焰棒",1,120,"酿造、狙击枪与弹药"),
 ("ghast_tear","恶魂之泪",1,192,"再生药水"),
 ("ender_pearl","末影珍珠",2,96,"探索与传送"),
 ("crying_obsidian","哭泣的黑曜石",2,96,"重生锚"),
 ("netherite_scrap","下界合金碎片",1,720,"高级枪械与合金")],
"许可":[("greytrade:northern_permit","北方兵器军火贸易许可",1,PERMIT,"每次开通或升档消耗一张")],
}
if __name__=="__main__":
    write_costs()
