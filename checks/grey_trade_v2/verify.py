"""用整数权重校验发行数据、概率矩阵和交易门槛。"""
import csv,json
from collections import Counter
from balance import DATA,OUT,read

def check_stress(rows,key,n,dist,base):
    # 用逐箱整数分布交叉验证均值、弹药盈亏、许可门槛及 0%～100% 阵亡率下的等价性。
    total=base**n
    assert sum(dist.values())==total
    gross=sum(g*count for g,count in dist.items())/total
    for cost in (0,24,44,84,132,152,168,380):
        expected=[f'{sum(c for g,c in dist.items() if g>=cost+t)/total*100:.4f}%' for t in (0,300)]
        for death in (0,20,40,100):
            actual=rows.pop((key,n,cost,f'{death:.4f}%'))
            assert abs(float(actual[0])-(gross-cost))<.000006 and actual[1:]==expected, (key,n,cost,death)

def check():
    d=read(DATA/'balance.json')
    p=read(DATA/'loot-v2.json')
    assert d['settlementVersion']=='0.4' and d['version']==p['version']=='0.2'
    assert p['unit']==10**6 and p['rolls']==1 and len(p['items'])==36
    assert (len(p['defaults']),len(p['overrides']),len(p['disabled']))==(119,6,2)
    items=p['items']
    with (OUT/'01-搜获物图鉴.csv').open(encoding='utf-8-sig',newline='') as file:
        for row,item in zip(csv.DictReader(file),items,strict=True):
            assert row['物品ID']==item['id'] and int(row['回收G'])==item['g']
            assert row['回收奖励']==('外部记忆·'+item['color']+' ×1' if item['color'] in ('紫','金','红') else '')
    with (OUT/'09-弹药与撤离压力.csv').open(encoding='utf-8-sig',newline='') as file:
        header,*cases=csv.reader(file)
        assert header=='路线 箱数 整趟阵亡率 弹药支出G 平均净G 不亏概率 净攒一证概率'.split()
        stress={(k,int(n),int(cost),rate):result for k,n,rate,cost,*result in cases}
        assert len(stress)==len(cases)==3*4*8*4
    assert len(set(i['id'] for i in items))==36 and all(i['id'].startswith('greytrade:find/') for i in items)
    assert not set(i['id'] for i in items)&set(k['id'] for k in d['goods']+d['guns']+d['ammo'])
    used=[r for r in d['rules'] if r['grade']!='-']
    assert len(used)==125
    rows=list(csv.reader((OUT/'03-逐箱逐件概率.csv').open(encoding='utf-8-sig')))
    assert rows[0][7:-1]==[x['name'] for x in items]
    assert len(rows)==126
    for x,row in zip(used,rows[1:]):
        v=x['ppm']
        assert v==(p['defaults'][x['id']] if not x['structure'] else next(t['weights'] for t in p['overrides'] if t['structure']==x['structure'] and t['table']==x['id']))
        assert sum(v)==10**6 and min(v)>=0 and len(v)==36 and all(isinstance(a,int) for a in v)
        assert row[0]==x['id'] and [round(float(s[:-1])*10000) for s in row[7:-1]]==v
        assert [sum(v[j:j+6]) for j in range(0,36,6)]==[i*100 for i in d['grades'][x['grade']][1]]
        assert [sum(v[j::6]) for j in range(6)]==[i*10000 for i in d['themes'][x['theme']]]
        assert abs(sum(i['g']*w for i,w in zip(items,v))*1e-6-x['mean'])<.000006
    assert all(any(x['ppm'][i] and x['n'] for x in used) for i in range(36))
    # 独立逐箱推进，使用完整 G 整数金额和任意精度分数的分子。
    for key,codes in [('补给','ABC'),('常规','LD'),('攻坚','EFG'),('全图','ABCLDEFG')]:
        group=d['groups'][key];weights=Counter()
        for x in used:
            if x['grade'] in codes:
                for i,n in enumerate(x['ppm']):weights[items[i]['g']]+=n*x['n']
        base=sum(weights.values());assert base==group['n']*10**6
        dist={0:1}
        for n in range(1,16):
            result=Counter()
            for a,w in weights.items():
                if w:
                    for v,c in dist.items():result[v+a]+=w*c
            dist=result
            if n in (3,5,10,15) and key!='全图':
                check_stress(stress,key,n,dist,base)
            if n==10:
                ten=dist
        dist=ten
        cumulative=0;med=[]
        for value in sorted(dist):
            cumulative+=dist[value]
            while len(med)<3 and cumulative*10>=[1,5,9][len(med)]*base**10:med.append(value)
        assert med==group['ten']
        for g,k in [(132,'reload10'),(268,'rifle10'),(300,'permit10')]:
            assert abs(sum(c for v,c in dist.items() if v>=g)/base**10-group[k])<.000006
    assert not stress
    assert len(d['routes'])==72 and sum(x['n']*x['sites'] for x in d['routes'])==1213
    assert all(abs(sum(d['rules'][i]['mean']*n for i,n in x['combo'])-x['mean'])<.00001 for x in d['routes'])
    for x in d['guns']:
        assert x['kit']==x['price']+x['cost'] and x['self']==x['kit']+300*x['P']
        assert x['all']==x['self']+x['I']//8*32+x['D']*160
    g=next(x for x in d['guns'] if x['id']=='tacz:m4a1')
    assert [g[k] for k in ['kit','self','all']]==[268,568,3192]
    assert d['groups']['常规']['target']['300']==[7,11,15]
    assert d['groups']['常规']['target']['568']==[13,20,25]
    assert abs(sum(x['copies']*x['g'] for x in d['items'])-50207.23434)<.001
    assert sum(x['n'] for x in used)==1812
    assert len(list(OUT.glob('[01][0-9]-*.csv')))==11
    assert json.loads((OUT/'归航贸易·搜获物与经济.html').read_text('utf8').split('const d=',1)[1].split('\nconst $=',1)[0])==d
    print('已核对 4,500 个概率、36 件回收价与记忆、72 种场景、四组整数分布、384 组阵亡与弹耗对照、78 套报价和手册数据。')
if __name__=='__main__':check()
