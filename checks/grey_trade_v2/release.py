"""生成可离线查看的目录、价格与收藏计划，同时核对压缩包。"""
from balance import calculate, OUT, DATA, HERE, sheet, save, r, pct, reps, mass, chance, quant, read
import json, math, re, zipfile

def export(d):
    items,groups,rules=d['items'],d['groups'],d['rules']
    valid=[x for x in rules if 'ppm' in x]
    sheet('01-搜获物图鉴','物品ID 品质 品类 名称 回收G 回收奖励 图标特征 鉴定说明 推荐箱型之一 该箱单抽率 初始图期望件数 初始图至少一件'.split(),[
        [x['id'],x['color'],x['category'],x['name'],x['g'],'外部记忆·'+x['color']+' ×1' if x['color'] in '紫金红' else '',
         x['icon'],x['desc'],x['best'],pct(x['peak']/1e6),x['copies'],pct(x['hit'])] for x in items])
    head='外层表ID 限定结构ID 地点 容器 档位 主题 样本数'.split()
    def prefix(x):return [x['id'],x['structure'] or '默认',x['place'],x['room'],x['grade'],x['theme'],x['n']]
    sheet('02-建筑与房间',head+['状态','单箱均值G']+d['colors']+d['categories'],[
        prefix(x)+(['启用',x['mean']]+[pct(v/10000) for v in d['grades'][x['grade']][1]]+[pct(v/100) for v in d['themes'][x['theme']]] if 'ppm' in x else ['未匹配，停发']+['']*13) for x in rules])
    sheet('03-逐箱逐件概率',head+[x['name'] for x in items]+['合计'],[prefix(x)+[pct(v/1e6) for v in x['ppm']]+['100.0000%'] for x in valid])
    sheet('04-整处探索', '结构ID 组合编号 同类地点数 箱桶数 已匹配表的箱桶数 组成 旧稿均值G 新均值G P10 P50 P90 至少一金或红 至少一红 足够许可证 足够首购M4含证不含矿'.split(),[
        [x['structure'],x['variant'],x['sites'],x['blocks'],x['n'],'、'.join(rules[j]['place']+'·'+rules[j]['room']+'×'+str(n) for j,n in x['combo']),x['before'],x['mean'],*x['q'],*[pct(x[k]) for k in ('gold','red','permit','rifle')]] for x in d['routes']])
    m=groups['常规']['mean']
    sheet('05-北方起装','枪种 档位 名称 GunId 裸枪G 弹药 AmmoId 每批发数 一批G 已解锁起装G 累计铁 累计钻 累计证 自备矿首购G 全买首购G 已解锁折算常规箱 自备矿折算常规箱 全买折算常规箱'.split(),[
        [x['kind'],'T'+str(x['tier']),x['name'],x['id'],x['price'],x['ammo'],x['ammoId'],x['n'],x['cost'],x['kit'],x['I'],x['D'],x['P'],x['self'],x['all'],*[round(x[k]/m,2) for k in ('kit','self','all')]] for x in d['guns']])
    sheet('06-格雷供货','分区 商品 ID 每批数量 每批G 单价G 平均折算常规箱 说明'.split(),[
        [x['category'],x['name'],x['id'],x['count'],x['price'],r(x['price']/x['count']),round(x['price']/m,2),x['note']] for x in d['goods']])
    sheet('07-七线会员','枪种 档位 本档铁 本档钻 本档证 累计铁 累计钻 累计证 累计自备矿G 累计全买G'.split(),[
        [d['types'][x['type']],'T'+str(x['tier']),x['iron'],x['diamond'],x['permits'],x['I'],x['D'],x['P'],x['P']*300,x['all']] for x in d['levels']])
    sheet('08-首次攒够','取样范围 目标G P10箱数 P50箱数 P90箱数'.split(),[[k,t,*v] for k,rec in groups.items() for t,v in rec['target'].items()])
    stress=[]
    for k in ['补给','常规','攻坚']:
        for n in (3,5,10,15):
            x=reps(mass(groups[k]['ppm']),n)
            # 阵亡率列仅作对照，按实际开箱数计算，回收面值与行程的结束方式无关。
            gross=n*sum(it['g']*w for it,w in zip(items,groups[k]['ppm'],strict=True))/1e6
            for death_rate in (0,.2,.4,1):
                for cost in (0,24,44,84,132,152,168,380):
                    stress.append([k,n,pct(death_rate),cost,r(gross-cost),pct(chance(x,cost)),pct(chance(x,300+cost))])
    sheet('09-弹药与撤离压力','路线 箱数 整趟阵亡率 弹药支出G 平均净G 不亏概率 净攒一证概率'.split(),stress)
    sheet('10-供给结构','档位 箱桶 单箱G 十箱P10 十箱P50 十箱P90 十箱够一证 十五箱够一证 十箱出红 十箱够已解锁M4套装'.split(),[
        [k,x['n'],x['mean'],*x['ten'],*[pct(x[f]) for f in ['permit10','permit15','red10','rifle10']]] for k,x in groups.items()])
    sheet('11-弹药','弹种 AmmoId 每批发数 每批G 每发G 最低解锁档任一 适配枪数 每常规十箱均值可买批数'.split(),[
        [a['name'],a['id'],a['count'],a['price'],r(a['price']/a['count']),'、'.join(k+'T'+str(max(x['tier'] for x in d['guns'] if x['ammoId']==a['id'] and x['kind']==k)) for k in d['types'].values() if any(x['kind']==k and x['ammoId']==a['id'] for x in d['guns'])),sum(x['ammoId']==a['id'] for x in d['guns']),math.floor(m*10/a['price'])] for a in d['ammo']])
    save('loot-v2',dict(version='0.2',dimension='minecraft:overworld',unit=1000000,rolls=1,
        items=[{k:x[k] for k in ['id','name','g','color','category']} for x in items],
        defaults={x['id']:x['ppm'] for x in valid if not x['structure']},
        overrides=[dict(structure=x['structure'],table=x['id'],weights=x['ppm']) for x in valid if x['structure']],
        disabled=[x['id'] for x in rules if 'ppm' not in x]))
    payload=json.dumps(d,ensure_ascii=False,separators=(',',':'))
    page=(HERE/'explore.html').read_text('utf8').replace('__MODEL__',payload)
    assert page.count('</script>')==1 and '__MODEL__' not in page
    (OUT/'归航贸易·搜获物与经济.html').write_text(page,'utf8')
    (OUT/'设计说明.md').write_text((HERE/'design.md').read_text('utf8'),'utf8')

def package():
    assets=[OUT/'设计说明.md',OUT/'归航贸易·搜获物与经济.html',*sorted(OUT.glob('[01][0-9]-*.csv')),*[DATA/(k+'.json') for k in ['clusters','baseline','index','balance','loot-v2']]]
    files={p.relative_to(OUT).as_posix():p for p in assets}
    files.update({'source/'+name:HERE/name for name in ['balance.py','catalog.py','release.py','verify.py','explore.html','design.md']})
    assert len(files)==24 and len(set(files))==24
    for name,p in files.items():
        s=p.read_text('utf-8-sig')
        assert not re.search(r'(?i)(?:C:[\\/](?:Users|Devs)|password\s*=|bearer\s+[a-z0-9]{10}|(?:\d{1,3}\.){3}\d{1,3}:\d{2,5})',s),name
    for dest in re.findall(r'\]\(([^)]+)\)',files['设计说明.md'].read_text('utf8')):assert dest in files,dest
    target=OUT.parent/'归航贸易-专属搜获物与经济-0.4.zip'
    with zipfile.ZipFile(target,'w',zipfile.ZIP_DEFLATED) as archive:
        for name,p in files.items():archive.write(p,name)
    with zipfile.ZipFile(target) as z:assert z.testzip() is None and set(z.namelist())==set(files)
    print(target,len(files),target.stat().st_size)
if __name__=='__main__':
    from verify import check
    export(calculate())
    check()
    package()
