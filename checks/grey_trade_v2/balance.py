"""用 0.1 两店报价和 R2000 初始图复算 0.2 掉落及 0.4 全价回收。Python 3.11+ 和 NumPy。"""
from pathlib import Path
from collections import Counter
from functools import lru_cache
import csv, json, hashlib, math
import numpy as np
from catalog import ITEMS, GRADES, THEMES, ROOMS, COLORS, CATEGORIES

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
OUT=ROOT/'outputs/steam-181/grey-trade-v2'
if not OUT.is_dir(): OUT=HERE.parent
DATA=OUT/'data'
def read(p):return json.loads(p.read_text('utf8'))
def save(name,x): (DATA/(name+'.json')).write_text(json.dumps(x,ensure_ascii=False,indent=2)+'\n','utf8')
def sheet(name,headers,rows):
    with (OUT/(name+'.csv')).open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.writer(f);w.writerow(headers)
        for row in rows:
            assert len(row)==len(headers)
            w.writerow(row)
def r(x):return round(float(x),5)
def pct(x):return f'{x*100:.4f}%'
def mass(ppm): return np.bincount(prices,weights=np.array(ppm)/1e6,minlength=int(max(prices))+1)
def conv(a,b):
    c=np.convolve(a,b) if min(len(a),len(b))<400 else fft(a,b)
    return c/c.sum()
def fft(a,b):
    size=len(a)+len(b)-1
    N=1<<(size-1).bit_length()
    c=np.fft.irfft(np.fft.rfft(a,N)*np.fft.rfft(b,N),N)[:size]
    c[c<1e-15]=0
    return c
def reps(a,n):
    v=np.ones(1)
    while n:
        if n&1:v=conv(v,a)
        n//=2
        if n:a=conv(a,a)
    return v
def chance(x,t):return float(x[math.ceil(t/2):].sum())
def quant(x):return (np.searchsorted(np.cumsum(x),[.1,.5,.9])*2).tolist()
def gates(dist,targets):
    # 2 G 一格。单次价值至少 8 G，累积到目标后无需保留更高的各点。
    q={t:[] for t in targets};v=np.ones(1);idx=np.flatnonzero(dist)
    for n in range(1,1+math.ceil(max(targets)/8)):
        length=min(len(v)+int(idx[-1]),math.ceil(max(targets)/2))
        w=np.zeros(length)
        for j in idx:
            if j<length:
                s=min(len(v),length-j);w[j:j+s]+=v[:s]*dist[j]
        v=w;miss=np.cumsum(w)
        for t,x in q.items():
            p=1-miss[min(len(miss),math.ceil(t/2))-1]
            while len(x)<3 and p>=[.1,.5,.9][len(x)]-1e-12:x.append(n)
        if all(len(x)==3 for x in q.values()):break
    assert all(len(x)==3 for x in q.values())
    return q
def stats(p):
    a=mass(p);v=reps(a,10)
    return dict(mean=r(np.dot(p,prices*2)/1e6),ten=quant(v),permit10=r(chance(v,300)),permit15=r(chance(reps(a,15),300)),
                red10=r(1-(1-sum(p[-6:])/1e6)**10),rifle10=r(chance(v,268)),reload10=r(chance(v,132)))
def calculate():
    global prices
    prices=np.array([x['g']//2 for x in ITEMS])
    assert len(set(x['id'] for x in ITEMS))==len(set(x['name'] for x in ITEMS))==36
    assert all(x['g']%2==0 and x['g']>=8 for x in ITEMS)
    assert all(sum(t)==100 and len(t)==6 and min(t)>=0 for t in THEMES.values())
    assert all(sum(w)==10000 and len(w)==6 and min(w)>=0 for _,w in GRADES.values())
    # 保留 0.1 快照，避免用新版房间规则反向覆盖历史对照。
    market=read(DATA/'baseline.json');src=read(DATA/'index.json')
    clusters=read(DATA/'clusters.json')
    ids=[x['id'] for x in src]
    assert hashlib.sha256('\n'.join(ids).encode()).hexdigest()=='878a6b1d751767548be43a299aabda6f3ba1836d4bf65571f2abcf764e0597fe'
    sizes=Counter({x['id']:x['chests']+x['barrels'] for x in src})
    places=Counter(clusters['multi_match'])+Counter(clusters['unmatched'])
    for ss in clusters['groups'].values():
        for site in ss:
            assert site['blocks']==sum(site['tables'].values())
            for k,x in site['tables'].items():places[k]+=x*site['sites']
    assert places==sizes and len(ids)==len(ROOMS)==121
    rules=[]
    def add(i,place,room,g,t,structure='',count=None):
        s=src[i];k=ids[i]
        row=dict(id=k,structure=structure,place=place,room=room,grade=g,theme=t,n=sizes[k] if count is None else count)
        if g!='-':
            p=[x*y for x in GRADES[g][1] for y in THEMES[t]]
            assert sum(p)==10**6
            row.update(ppm=p,**stats(p))
        else:assert s['profile']=='待核'
        rules.append(row)
    for i,line in enumerate(ROOMS):add(i,*line.split())
    # 只有唯一匹配的结构实例可覆盖，绝不叠加。其余回落到外层表。
    for i,st,name,room,g,t in [
        (81,'deepslate_camp','深板岩营地','武器箱','E','军械'),
        (86,'deepslate_camp','深板岩营地','营房','D','岗哨'),
        (86,'underground_house','地下屋','生活区','C','住家'),
        (89,'underground_house','地下屋','工具箱','C','铁工'),
        (88,'bunker','地下掩体','守备室','D','军械'),
        (94,'bunker','地下掩体','墓室','C','废墟')]:
        st='nova_structures:'+st
        c=sum(x['sites']*x['tables'].get(ids[i],0) for x in clusters['groups'][st])
        assert c>0
        rules[i]['n']-=c
        add(i,name,room,g,t,st,c)
    assert all(x['n']>=0 for x in rules)
    valid=[x for x in rules if x['grade']!='-']
    assert sum(x['n'] for x in valid)==1812 and len(valid)==125
    byid={(x['id'],x['structure']):x for x in valid}
    def mix(rs):
        c=sum(x['n'] for x in rs)
        p=sum(np.array(x['ppm'])*x['n'] for x in rs)/c
        return dict(n=c,ppm=p.tolist(),**stats(p))
    groups={g:mix([x for x in valid if x['grade']==g]) for g in GRADES}
    groups['全图']=mix(valid)
    groups['常规']=mix([x for x in valid if x['grade'] in 'LD'])
    groups['补给']=mix([x for x in valid if x['grade'] in 'ABC'])
    groups['攻坚']=mix([x for x in valid if x['grade'] in 'EFG'])
    groups['地牢']=mix([rules[63]])
    groups['古迹']=mix([rules[97]])
    targets=[32,48,84,104,132,148,160,180,240,268,300,356,480,568,656,720,948,1244,1576,2228,2820,3192,3200,3280,6000]
    for k,x in groups.items(): x['target']=gates(mass(x['ppm']),targets)
    items=[]
    for j,it in enumerate(ITEMS):
        vs=[x for x in valid if x['n'] and x['ppm'][j]]
        best=max(vs,key=lambda v:v['ppm'][j])
        mean=sum(x['ppm'][j]*x['n']/1e6 for x in vs)
        prob=1-math.prod((1-x['ppm'][j]/1e6)**x['n'] for x in vs)
        items.append(dict(it,best=best['place']+' · '+best['room'],peak=best['ppm'][j],copies=round(mean,6),hit=round(prob,7)))
    oldg={k:sum(i['price']*v for i,v in zip(market['finds'],w))/10000 for k,w in market['profiles'].items()}
    old={x['id']:oldg.get(x['profile'],0) for x in src}
    routes=[]
    for st,sites in clusters['groups'].items():
        for ix,s in enumerate(sites):
            lines=[];ev=0.;odds=1.;rich=1.;cnt=0;combo=[]
            for k,n in s['tables'].items():
                x=byid.get((k,st),byid.get((k,'')))
                if not x: continue
                cnt+=n;ev+=n*x['mean']
                odds*=(1-sum(x['ppm'][-6:])/1e6)**n
                rich*=(1-sum(x['ppm'][-12:])/1e6)**n
                combo.append([rules.index(x),n])
                lines.append(reps(mass(x['ppm']),n))
            v=np.ones(1)
            for a in lines:v=conv(v,a)
            assert abs(np.dot(v,np.arange(len(v))*2)-ev)<.005
            routes.append(dict(structure=st,variant=ix+1,sites=s['sites'],blocks=s['blocks'],n=cnt,mean=r(ev),before=r(sum(old[k]*n for k,n in s['tables'].items())),
                              q=quant(v),red=r(1-odds),gold=r(1-rich),permit=r(chance(v,300)),rifle=r(chance(v,568)),
                              ammo=r(chance(v,132)),combo=combo))
    assert sum(x['sites'] for x in routes)==220
    guns=[];goods=market['goods'];ammo=market['ammo'];levels=market['levels']
    assert [len(a) for a in (goods,ammo,levels,market['guns'])]==[48,24,21,78]
    for line in levels:
        ls=[l for l in levels if l['type']==line['type'] and l['tier']>=line['tier']]
        line.update(I=sum(l['iron'] for l in ls),D=sum(l['diamond'] for l in ls),P=sum(l['permits'] for l in ls))
        assert line['I']%8==0
        line['all']=line['I']*4+line['D']*160+line['P']*300
    for x in market['guns']:
        a=next(y for y in ammo if y['id']==x['ammo'])
        l=next(y for y in levels if y['type']==x['type'] and y['tier']==x['tier'])
        kit=x['price']+a['price']
        guns.append(dict(id=x['id'],name=x['name'],kind=market['types'][x['type']],tier=x['tier'],price=x['price'],ammo=a['name'],ammoId=a['id'],n=a['count'],cost=a['price'],
                         kit=kit,I=l['I'],D=l['D'],P=l['P'],self=kit+l['P']*300,all=kit+l['all']))
    assert sum(x['price'] for x in guns)==29864 and sum(x['cost'] for x in guns)==4176
    assert sum(l['all'] for l in levels if l['tier']==1)==92432
    model=dict(version='0.2',settlementVersion='0.4',colors=COLORS,categories=CATEGORIES,items=items,grades=GRADES,themes=THEMES,rules=rules,groups=groups,routes=routes,
               goods=goods,guns=guns,levels=levels,types=market['types'],ammo=ammo,old=sum(old[k]*n for k,n in sizes.items()))
    save('balance',model)
    return model
if __name__=='__main__':
    d=calculate()
    for k,x in d['groups'].items():
        print(k,x['n'],x['mean'],x['ten'],x['permit10'],x['permit15'],x['target'][300],x['target'][568])
    print('红',[(x['name'],x['copies'],x['hit']) for x in d['items'][-6:]])
    for x in d['routes']:
        if x['n']>19 or x['structure'].endswith(('small_blimp','deepslate_camp','trial_chambers','abandoned_temple')):
            print(x['structure'],x['n'],x['mean'],x['q'],x['before'],x['gold'],x['red'])
