'use strict';
const $=q=>document.querySelector(q), C=window.CATALOG;
const stores={
 grey:{name:'格雷商行',quote:'带回来的宝贝，件件都算数。',tabs:{sell:'回收',supply:'物资',album:'图鉴'}},
 north:{name:'北方兵器',quote:'挑把趁手的，弹药也给你备齐。',tabs:{guns:'枪械',ammo:'弹药',members:'会员',extras:'扩展'}},
 tech:{name:'泰克改枪店',quote:'告诉我枪型，剩下的交给我。',tabs:{parts:'全部',瞄具:'瞄具',枪口:'枪口',握把:'握把',枪托:'枪托',激光:'激光',弹匣:'弹匣'}}
};
const types=['手枪','冲锋枪','步枪','霰弹枪','狙击枪','机枪','重型武器'];
const rarity={灰:'普通',绿:'优良',蓝:'精良',紫:'稀有',金:'史诗',红:'传说'};
const goods=Object.values(C).flat(),find=id=>goods.find(i=>i.id===id),resolveGun=id=>C.guns.find(i=>i.id===id);
const permit='greytrade:northern_permit',iron='minecraft:iron_ingot',diamond='minecraft:diamond';
const priority=['tacz:ak47','tacz:m4a1','tacz:hk416d','tacz:scar_l','tacz:aug','tacz:g36k','tacz:scar_h','tacz:m16a4','tacz:qbz_191','tacz:sight_coyote','tacz:scope_acog_ta31','tacz:sight_552','tacz:scope_mk5hd','tacz:scope_vudu','tacz:sight_t1'];
const priorityOf=i=>priority.indexOf(i.id)<0?200:priority.indexOf(i.id);
const appearance={north:'guns',grey:'sell',tech:'parts'};
const initPage=shop=>({tab:appearance[shop],cat:shop==='north'?'步枪':'全部',q:'',sort:'默认',fav:false,afford:false,fit:'',sel:'',kit:false,payment:"mixed",qty:1,pin:'',top:0});
const cargo=sample=>Object.fromEntries(Object.entries(sample).map(([id,n])=>['greytrade:find/'+id,n]));
function demo(){
 return {balance:2680,mem:{紫:8,金:4,红:2},tiers:{手枪:2,步枪:2,冲锋枪:3,狙击枪:3,霰弹枪:3},bag:{[iron]:384,[diamond]:18,[permit]:1,'createbigcannons:steel_ingot':8,'create:brass_ingot':8,'create:precision_mechanism':2,'minecraft:gold_ingot':1},crate:{},flight:null,dropNotice:'',peerBag:{},log:[],fav:new Set(),
  sell:cargo({recorder:1,gears:3,binoculars:1,core:1,gold_watch:1,radio:2,spindle:1,sight:2,gyro:1}),
  trip:cargo({dossier:1,flask:2,gauge:1,board:2}),
  seen:new Set(),pages:Object.fromEntries(Object.keys(stores).map(s=>[s,initPage(s)]))}
}
let acc=demo(),store=Object.hasOwn(stores,location.hash.slice(1))?location.hash.slice(1):'grey',s=acc.pages[store];
let selection=null,view=[],section='',returnTo=null,modal='',noticeTimer,deliveryTimer,invoice,opener;
const esc=t=>String(t).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const fmt=n=>n.toLocaleString('zh-CN'),money=n=>`<span class="money">${coin()}<b>${fmt(n)}</b> G</span>`;
const crystal=(c,n=1)=>`<span class="cost" title="${c}色记忆" aria-label="${c}色记忆 ${n}">${gem(c)}<b>${n}</b></span>`;
const hints={sell:'搜索搜获物',supply:'搜索材料或许可',album:'搜索物品或地点',guns:'搜索枪名或弹药',ammo:'搜索弹药或枪型',members:'搜索会员线',extras:'搜索扩展装备',parts:'搜索配件或枪型'};
function button(action,label,val='',cls='',extra=''){
 return `<button type="button" data-do="${action}" data-v="${esc(val)}" class="${cls}" ${extra}>${label}</button>`;
}
const iconBtn=(action,icon,title,val='',active=false)=>button(action,ico(icon,active&&icon==='star'),val,`iconBtn ${active?'on':''}`,`title="${esc(title)}" aria-label="${esc(title)}" aria-pressed="${active}"`);
const tone=i=>hues[i.tier]||'#96b2cb';
const badge=i=>i.tier?`<span class="tier" style="--tone:${tone(i)}">${rarity[i.tier]||i.tier}</span>`:'';
const mqty=id=>acc.bag[id]||0;
function owned(i){return (acc.tiers[i.category]||4)<=Number(i.tier.slice(1))}
function unlocked(i){
 if(i.ammoId||i.line&&section==='extras')return owned(i);
 if(C.ammo.includes(i))return i.fits.some(id=>owned(resolveGun(id)));
 return true;
}
function unitPrice(i){return section==='guns'&&s.kit?i.pack:i.price}
function possible(i){
 if(!i.available)return false;
 if(section==='members')return !owned(i)&&Number(i.tier[1])===(acc.tiers[i.category]||4)-1&&mqty(iron)>=i.iron&&mqty(diamond)>=i.diamond&&mqty(permit)>=i.permit;
 if(section==='album')return acc.seen.has(i.id);
 if(section==='sell')return true;
 if(section==='guns'){const t=pricePlan(i);return unlocked(i)&&!t.blocked&&t.due<=acc.balance}
 return unlocked(i)&&unitPrice(i)<=acc.balance&&(!i.memory||acc.mem[i.memory]>0);
}
function initializeAlbum(){acc.seen=new Set([...Object.keys(acc.sell),...Object.keys(acc.trip)])}
initializeAlbum();
function total(list){
 const lines=Object.entries(list).filter(([,n])=>n>0),mem={紫:0,金:0,红:0};let sum=0,qty=0;
 for(const [id,n] of lines){const i=find(id);sum+=i.price*n;qty+=n;if(i.memory)mem[i.memory]+=n}
 return {sum,qty,mem,lines};
}
function nameOf(i){return i.name.replace(/【机械动力】/g,'机械 · ').replace(/【安山科技】/g,'安山 · ')}
function memList(m){return Object.keys(m).filter(h=>m[h]).map(h=>crystal(h,m[h])).join('')}
function navigate(dest){
 if(dest===store)return;
 s.top=$('#rack').scrollTop;
 store=dest;s=acc.pages[store];
 if(location.hash!==`#${store}`)history.replaceState(null,'',`#${store}`);
}
function resetPage(tab){
 let fit=store==='tech'?s.fit:'';
 Object.assign(s,initPage(store),{tab,cat:'全部',fit});
}
function cross(dest,tab,sel,category,fit='',q=''){
 returnTo={store,previous:returnTo,state:{...s,top:$('#rack').scrollTop}};
 navigate(dest);resetPage(tab);Object.assign(s,{sel,fit,q,cat:category||'全部'});
 draw(true);
}
function back(){
 if(!returnTo)return;
 const prev=returnTo;returnTo=prev.previous;navigate(prev.store);Object.assign(s,prev.state);draw(true)
}
// 两组可能同时有同名货物。选择、方向键和回执都按所属货单区分。
const rowKey=i=>i?.batch?i.batch+'|'+i.id:i?.id;
const recycling=()=>['trip','sell'].flatMap(batch=>total(acc[batch]).lines.map(([id,n])=>({...find(id),batch,units:n})));
function inCategory(i,c){
 return c==='全部'||(section==='parts'?i.tier===c:section==='ammo'?i.fits.some(k=>resolveGun(k).category===c):i.category===c);
}
function contents(){
 section=store==='tech'?'parts':s.tab;
 let list;
 if(section==='sell')list=recycling();
 else list=[...C[section==='album'?'finds':section]];
 if(section==='parts'){
  if(s.fit)list=list.filter(i=>i.available&&i.fits.includes(s.fit));
  if(s.tab!=='parts')list=list.filter(i=>i.slot===s.tab);
 }
 if(s.fav)list=list.filter(i=>acc.fav.has(i.id));
 if(s.afford)list=list.filter(possible);
 const words=s.q.toLowerCase().trim().split(/\s+/).filter(Boolean);
 return list.filter(i=>{
  if(!words.length)return true;
  const text=[i.name,nameOf(i),i.id,i.category,i.tier,rarity[i.tier],i.source,i.slot,i.ammoName,i.ammoId,i.spec,...(i.fits||[]).flatMap(id=>[id,resolveGun(id)?.name])].join(' ').toLowerCase();
  const normalized=text.replace(/[-.\s_]/g,'');
  return words.every(w=>section==='guns'&&/^t[1-3]$/.test(w)?i.tier.toLowerCase()===w:text.includes(w)||(w.replace(/[-.\s_]/g,'')&&normalized.includes(w.replace(/[-.\s_]/g,''))));
 }).sort((a,b)=>a.batch!==b.batch?(a.batch==='trip'?-1:1):s.sort==='低价'?unitPrice(a)-unitPrice(b):s.sort==='高价'?unitPrice(b)-unitPrice(a):s.sort==='档位'?a.tier.localeCompare(b.tier):priorityOf(a)-priorityOf(b));
}
function renderHead(){
 document.body.dataset.store=store; document.title=`${stores[store].name} · 归航贸易 MC 风格试用`;
 $('#head').innerHTML=`<div class="brand">${crest()}<strong>归航贸易</strong></div>
 <nav aria-label="切换商店">${Object.entries(stores).map(([id,spec])=>button('store',ico(id)+spec.name,id,id===store?'selected':'',`aria-pressed="${id===store}" title="切换到${spec.name}"`)).join('')}</nav>
 <div class="wallet">${button('wallet',money(acc.balance)+`<span class="rule"></span>`+memListAll(),'','rich','aria-label="查看余额和记忆"')}${crateButton()}</div>`;
}
function memListAll(){return ['紫','金','红'].map(h=>crystal(h,acc.mem[h])).join('')}
function renderBanner(){
 const spec=stores[store];
 $('#portrait').innerHTML=`<div class="banner-art"></div><div class="bannerText"><h1>${spec.name}</h1><p>${spec.quote}</p></div>`;
}
const tabIcons={sell:'grey',supply:'bag',album:'book',guns:'gun',ammo:'rounds',members:'permit',extras:'plus',parts:'grid',瞄具:'scope',枪口:'muzzle',握把:'grip',枪托:'butt',激光:'laser',弹匣:'magazine'};
function renderTools(){
 const filterGun=store==='tech'?button('choose',ico('tech')+`<span>${s.fit?nameOf(resolveGun(s.fit)):'按枪型适配'}</span>`+ico('down'),'','pickGun'+(s.fit?' chosen':'')):'';
 $('#tools').innerHTML=`${filterGun}<label class="query">${ico('search')}<input id="q" type="search" value="${esc(s.q)}" placeholder="${hints[section]}" autocomplete="off" aria-label="${hints[section]}" maxlength="80"><kbd>/</kbd></label>
 ${s.afford||s.sort!=='默认'?button('clearFilter',(s.afford?'已筛选':s.sort)+ico('close'),'','applied'):''}
 ${iconBtn('favOnly','star','只看收藏','',s.fav)}
 ${iconBtn('filter','filter','筛选与排序','',s.afford||s.sort!=='默认')}`;
}
function renderFilters(matches){
 const categories=store==='tech'?['T3','T2','T1','T0']:store==='north'?types:section==='supply'?['矿石','工厂','航运','军需','异界','许可']:['工业','电子','航空','生活','文物','军需'];
 const sub=['全部',...categories].map(c=>{
  const count=matches.filter(i=>inCategory(i,c)).length;
  return button('cat',`${c}<small>${count}</small>`,c,c===s.cat?'active':'',`aria-pressed="${c===s.cat}"`);
 }).join('');
 const pages=Object.entries(stores[store].tabs);
 $('#filters').setAttribute('style',`--pages:${pages.length};--categories:${categories.length+1}`);
 $('#filters').innerHTML=pages.map(([key,name])=>{
  const open=s.tab===key;
  return button('tab',ico(tabIcons[key])+name+ico(open?'down':'right'),key,'railEntry'+(open?' active':''),`aria-expanded="${open}"`)
   +(open?`<div class="subnav">${sub}</div>`:'');
 }).join('');
}
function thumb(i,k){
 const group=k==='album'||k==='sell'?'finds':k;
 return `<span class="obj ${group}">${art(i,group)}</span>`;
}
function card(i,mixed){
 let amount=money(unitPrice(i)),corner=badge(i),count='',state='';
 if(section==='guns'&&s.kit)count='起装';
 if(section==='sell')count=(mixed?(i.batch==='trip'?'待交 ':'可收 '):'')+'×'+i.units;
 if(section==='members'){
  amount=owned(i)?'已解锁':'解锁 '+i.unlock+' 款';
  state=owned(i)?ico('tick'):'';
 }else if(section==='album'){
  if(!acc.seen.has(i.id))state='未发现';
 }else if(!i.available)state='停售';
 else if(!unlocked(i))state=ico('lock');
 if(section==='parts'&&i.memory)amount=crystal(i.memory)+amount;
 if(['supply','ammo'].includes(section))corner=`<span class="qty">×${i.qty}</span>`;
 const picked=i===selection;
 return `<article class="card${picked?' picked':''}${s.pin===i.id?' pinned':''}" style="--tone:${tone(i)}">
 ${button('select',`<span class="meta">${corner}${count?`<b class="${i.batch==='trip'?'due':''}">${count}</b>`:''}${state?`<span class="stock">${state}</span>`:''}</span>${thumb(i,section)}<span class="desc"><strong>${nameOf(i)}</strong><span class="amount">${amount}</span></span>`,rowKey(i),'pick',`aria-label="${i.batch==='trip'?'待交 ':i.batch==='sell'?'可收 ':''}${esc(i.name)}${i.price?' '+unitPrice(i)+' G':''}" aria-pressed="${picked}" title="${esc(i.name)}"`)}
 ${iconBtn('star','star',(acc.fav.has(i.id)?'取消收藏':'收藏')+i.name,i.id,acc.fav.has(i.id))}</article>`;
}
function featured(){
 if(section!=='members'||!selection||s.cat==='全部')return '';
 const i=selection, models=C.guns.filter(g=>g.category===i.category&&g.tier===i.tier);
 return `<div class="unlocked"><h3>${i.name} · ${models.length} 款枪械</h3><div class="models">${models.map(g=>button('seeGun',thumb(g,'guns')+'<span>'+nameOf(g)+'</span>',g.id,'',`title="${esc(g.name)}"`)).join('')}</div></div>`;
}
function renderList(){
 const rack=$('#rack');rack.className=section;
 const receipt=section==='sell'&&acc.log.find(e=>e.paidTrip);
 $('#receipt').innerHTML=receipt?`<div class="paidTrip">${ico('tick')}<strong>${receipt.paidTrip} 件已到账</strong><span>+${fmt(receipt.change)} G ${memList(receipt.mem)}</span>${button('log','查看记录')}</div>`:'';
 const mixed=section==='sell'&&total(acc.trip).qty>0&&total(acc.sell).qty>0;
 if(view.length)rack.innerHTML=view.map(i=>card(i,mixed)).join('')+featured();
 else{
  const noCargo=section==='sell'&&!total(acc.trip).qty&&!total(acc.sell).qty;
  const msg='货物已结清';
  rack.innerHTML=`<div class="empty">${ico(noCargo?'grey':s.fav?'star':'search')}<strong>${noCargo?msg:s.fav?'没有符合条件的收藏':'没有找到匹配的商品'}</strong>
  ${noCargo?button('tab','浏览图鉴','album','outline'):button('clear','清空搜索与筛选','','outline')}</div>`;
 }
 rack.scrollTop=s.top;
}
function renderFoot(){
 $('#foot').innerHTML=`<div>${button('bag',ico('back')+'返回背包','','return')}${returnTo?button('back',ico('back')+'返回'+(store!==returnTo.store?stores[returnTo.store].name:stores[store].tabs[returnTo.state.tab]),'','return'):''}<span class="flag">离线试用</span>${button('reset',ico('reset')+'重置试用','','link')}</div>
 <div class="shortcuts"><kbd>1</kbd><kbd>2</kbd><kbd>3</kbd>切换商店 <kbd>/</kbd>搜索 <kbd>Esc</kbd>返回</div>
 <div>${button('log',ico('history')+'交易记录'+(acc.log.length?' · '+acc.log.length:''),'','link')}</div>`;
}

function labelrow(title,value,cls=''){return `<div class="kv ${cls}"><span>${title}</span><strong>${value}</strong></div>`}
function primary(action,text,value='',disabled=false){return button(action,text,value,'primary',disabled?'disabled':'')}
function partsFor(i){return C.parts.filter(x=>x.available&&x.fits.includes(i.id))}
function jump(label,action,icon='tech',val=''){return button(action,ico(icon)+`<span>${label}</span>`+ico('right'),val,'jump')}
function performanceStats(i){
 const prev=resolveGun(s.pin),vs=prev&&prev!==i;
 const stats=[[i.pellets>1?'整发伤害':'首段伤害','damage'],['射速 / 分','rpm'],['弹容','capacity'],['穿甲率','pierce']];
 const numbers=stats.map(([title,k,f])=>{
  const value=f?f(i):i[k],n=parseFloat(i[k])-parseFloat(prev?.[k]);
  let delta=vs&&Number.isFinite(n)&&n?`<em class="${n>0?'up':'low'}">${n>0?'+':''}${+n.toFixed(2)}${k==='pierce'?'%':''}</em>`:'';
  return `<div><span>${title}</span><b>${value}${delta}</b></div>`;
 }).join('');
 return `<div class="stats">${numbers}</div>
 ${prev?button('pin',ico('compare')+`<span>${vs?'对比 '+nameOf(prev):'再选一把枪，查看差值'}</span>`+ico('close'),'','jump compare'):''}
 ${labelrow('射击模式',i.modes+(i.pellets>1?' · 每发 '+i.pellets+' 枚弹丸':''))}
 ${button('ammo',`<span>配套弹药</span><strong>${i.ammoName}${ico('right')}</strong>`,'','kv')}
 ${partsFor(i).length?jump('查看适配配件 · '+partsFor(i).length,'accessories'):labelrow('改装','暂无在售配件')}`;
}
function listing(i){
 if(section==='guns')return performanceStats(i);
 if(section==='parts'||section==='ammo'){
  const fit=Boolean(s.fit);
  return `${section==='parts'?labelrow('安装槽位',i.slot)+labelrow('性能',i.spec||'无附加参数'):labelrow('每批发放',`${i.qty} 发`)+labelrow('解锁条件',i.note)}
  ${fit?labelrow('当前适配',nameOf(resolveGun(s.fit)),'up'):''}
  ${i.fits.length?jump(`查看适配枪械 · ${i.fits.length}`,'fits','north'):''}
  ${section==='parts'&&i.available?'<p class="note">配件单独发放，需自行安装。</p>':''}`;
 }
 if(section==='members'){
  const level=acc.tiers[i.category], summary=labelrow('当前会员',level?'T'+level:'尚未开通')+labelrow('本级新增',i.unlock+' 款枪械');
  if(owned(i)){
   const count=C.guns.filter(g=>g.category===i.category&&owned(g)).length;
   return summary+labelrow('累计解锁',count+' 款'+i.category,'up')+
    (level>1?jump('查看 '+i.category+' T'+(level-1)+' 升级条件','members','north'):'<p class="note">这个类别的枪械已全部解锁。</p>');
  }
  const materials=[[iron,i.iron],[diamond,i.diamond],[permit,i.permit]].filter(([,n])=>n);
  const rows=materials.map(([k,n])=>labelrow(k===permit?'军火贸易许可':find(k).name,`${mqty(k)} / ${n}`,mqty(k)<n?'low':'')).join('');
  return summary+'<h3>升级材料 · 持有 / 所需</h3>'+rows+(mqty(permit)<i.permit?jump('购买军火贸易许可','permit','permit'):'');
 }
 if(section==='supply')return `${labelrow('每批数量',i.qty)}${i.id===permit?'':labelrow('每件单价',(i.price/i.qty).toLocaleString('zh-CN',{maximumFractionDigits:6})+' G')}${labelrow('背包已有',mqty(i.id))}${labelrow('用途',i.note)}${i.id===permit?jump('查看会员升级','members','north'):''}`;
 if(section==='extras')return labelrow('装备分类',i.category)+labelrow('原定报价',money(i.price));
 return `<p class="story">${i.note}</p>${labelrow('常见地点',i.source)}${labelrow('单件回收',money(i.price)+(i.memory?crystal(i.memory):''))}
 ${section==='album'?labelrow('图鉴记录',acc.seen.has(i.id)?'已发现':'尚未发现'):labelrow(i.batch==='trip'?'待交数量':'可收数量',i.units+' 件')}`;
}
function needMember(i){
 if(owned(i))return '已解锁';
 if((acc.tiers[i.category]||4)-1!==+i.tier[1])return '请先解锁 '+i.category+' '+i.previous;
 const a=[[iron,'铁锭',i.iron],[diamond,'钻石',i.diamond],[permit,'许可',i.permit]].filter(([id,,n])=>mqty(id)<n);
 return a.length?'还缺'+a.map(([id,n,q])=>` ${q-mqty(id)} ${n}`).join('、'):'';
}
function hiddenStock(batch){
 return view.filter(i=>i.batch===batch).length<total(acc[batch]).lines.length;
}
function sellFooter(){
 const trip=selection.batch==='trip',{qty,sum,mem}=total(acc[selection.batch]);
 const hidden=hiddenStock(selection.batch);
 const bill=`<div class="bill">${labelrow(trip?`交货合计 · ${qty} 件`:`直接回收 · ${qty} 件`,money(sum))}${labelrow('额外记忆',memList(mem)||'无')}</div>`;
 const all=primary('allStock',trip?'查看本趟全部货物':'查看全部可收货物');
 if(trip)return bill+(hidden?'<span>筛选隐藏了部分货物，先查看整趟清单。</span>'+all:
   labelrow(ico('point')+' 出生点交货区','已到达','up')+primary('deliver','交货并回收 · 5 秒'));
 return bill+button('buy','只回收一件 '+money(selection.price),'one','outline secondary')+(hidden?all:primary('buy','回收全部存货','all'));
}
function footerFor(i){
 if(!i.available)return `<p class="warning">${i.note}</p>`+primary('buy','暂停供应','',true);
 if(section==='sell')return sellFooter();
 if(section==='album')return jump('查看回收清单','sell','grey');
 if(section==='members'){
  const reason=needMember(i);
  if(owned(i))return primary('viewLine','查看本档 '+i.unlock+' 款枪械');
  return `${reason?`<p class="warning">${reason}</p>`:''}${primary('buy','升级至 '+i.name,'',!!reason)}`;
 }
 let opts='',price=i.price,action=section==='guns'?'购买裸枪':'购买';
 if(section==='guns'){
  opts=`<div class="kits">${[false,true].map(v=>button('kit',`<span>${v?'起装 · '+i.rounds+' 发':'裸枪'}</span>${money(v?i.pack:i.price)}`,v?'yes':'no',s.kit===v?'chosen':'',`aria-pressed="${s.kit===v}"`)).join('')}</div>`;
  if(s.kit){price=i.pack;action='购买起装'}
 }
 if(!unlocked(i))return `${opts}<p class="warning">${ico('lock')} ${section==='guns'?`需要${i.category}会员 ${i.tier}`:'尚未解锁适配枪型'}</p>`+primary('members','查看会员条件');
 if(section==='guns')return opts+gunPay(i);
 if(['supply','ammo'].includes(section)&&i.id!==permit){
  opts=labelrow('购买份数',button('quantity',ico('minus'),'-1','step',`aria-label="减少一份" ${s.qty===1?'disabled':''}`)+`<b>${s.qty}</b>`+button('quantity',ico('plus'),'1','step',`aria-label="增加一份" ${s.qty>=64?'disabled':''}`),'quantity')+labelrow('合计发放',i.qty*s.qty+(section==='ammo'?' 发':' 件'));
  price*=s.qty;
 }
 action=section==='supply'?(i.id===permit?'立即兑换':'买入背包'):'加入空投箱';
 const need=price>acc.balance?`还差 ${fmt(price-acc.balance)} G`:i.memory&&!acc.mem[i.memory]?`缺少 1 枚${i.memory}色记忆`:'';
 return `${opts}${need?`<p class="warning">${need}</p>${jump('去格雷回收','recycle','grey')}`:''}${primary('buy',action+' '+money(price)+(i.memory?crystal(i.memory):''),'',!!need)}`;
}
function renderDetail(){
 const i=selection;
 if(!i){$('#detail').innerHTML=`<div class="empty">${ico('empty')}<strong>没有选中的商品</strong></div>`;return}
 $('#detail').classList.toggle('gunDetail',section==='guns');
 const pin=section==='guns'?button('pin',ico('compare')+(s.pin?'取消对比':'对比'),'','outline mini'+(s.pin?' on':'')):'';
 const marks=Array.from({length:51},(_,n)=>`M${n*2} 6v-${n%5?2.5:6}`).join('');
 const artbox=`<div class="stage" style="--tone:${tone(i)}"><div class="reticle"></div>${thumb(i,section)}<svg class="ruler" viewBox="0 0 100 6" preserveAspectRatio="none" aria-hidden="true"><path d="${marks}" vector-effect="non-scaling-stroke" stroke="currentColor"/></svg></div>`;
 $('#detail').innerHTML=`<div class="details">
 <div class="detailHead">${button('hide',ico('back')+'商品列表','','compactBack')}<span class="type">${badge(i)}${i.category}</span>${pin}${iconBtn('star','star','收藏当前商品',i.id,acc.fav.has(i.id))}</div>
 <h2>${nameOf(i)}</h2>${artbox}<div class="specs">${listing(i)}</div>
 </div><div class="pay">${footerFor(i)}</div>`;
}
function draw(reset=false,typing=false){
 const old=$('#rack');if(!reset)s.top=old.scrollTop;
 const matches=contents();view=matches.filter(i=>inCategory(i,s.cat));
 selection=view.find(i=>rowKey(i)===s.sel)||view[0]||null;
 if(s.sel!==rowKey(selection)){s.qty=1;s.sel=rowKey(selection)||''}
 if(!typing){renderHead();renderBanner();renderTools();renderFoot()}
 renderFilters(matches);renderList();renderDetail();
 if(!selection||!matchMedia('(max-width: 820px)').matches)document.body.classList.remove('focused');
}
function flash(text){
 const t=$('#toast');t.textContent=text;t.classList.add('show');
 clearTimeout(noticeTimer);noticeTimer=setTimeout(()=>t.classList.remove('show'),2700)
}
function popup(type,title,html){
 const sheet=$('#sheet');
 if(!sheet.open)opener=document.activeElement;
 modal=type;sheet.dataset.dialog=type;
 sheet.innerHTML=`<div class="top"><h2 id="sheetTitle">${title}</h2>${iconBtn('close','close','关闭')}</div><div class="inside">${html}</div>`;
 if(!sheet.open)sheet.showModal();
 sheet.scrollTop=0;
}
function dismiss(){
 clearInterval(deliveryTimer);modal='';invoice=null;$('#sheet').close();opener?.focus?.({preventScroll:true})
}
function priceFor(i){return unitPrice(i)*s.qty}
function ask(v){
 const i=selection;if(!i?.available)return;
 let price=priceFor(i),qty=s.qty*i.qty,name=i.name,mem={},sub='',materials=null,receipt=[],sold={};
 if(section==='sell'){
  if(i.batch!=='sell'||!acc.sell[i.id]||(v==='all'&&hiddenStock('sell')))return;
  sold=v==='all'?{...acc.sell}:{[i.id]:1};
  const t=total(sold);price=-t.sum;mem=t.mem;
  name=v==='all'?`回收往期存货 · ${t.qty} 件`:`回收 ${i.name} ×1`;
  sub=`<div class="receipt">${t.lines.map(([id,n])=>labelrow(find(id).name+' ×'+n,money(find(id).price*n))).join('')}</div>`;
 }else if(section==='members'){
  if(needMember(i))return;
  materials={[iron]:i.iron,[diamond]:i.diamond,[permit]:i.permit};
  name='升级至 '+i.name;
  sub=Object.entries(materials).map(([k,n])=>labelrow(find(k).name,'−'+n)).join('');
 }else{
  if(!unlocked(i)||!['supply','guns','ammo','parts'].includes(section))return;
  receipt=[[i.id,qty]];name+=' ×'+qty;
  if(section==='guns'&&s.kit){name+=' · 起装';receipt.push([i.ammoId,i.rounds]);sub=labelrow(i.ammoName,'×'+i.rounds)}
  if(section==='guns'){
   const plan=pricePlan(i);
   if(plan.blocked)return;
   price=plan.due;materials=plan.take;
   sub=labelrow('支付方式',methods[s.payment])+Object.entries(materials).map(([k,n])=>labelrow(find(k).name,'−'+n)).join('')+
     (plan.ammo?labelrow(i.ammoName+' ×'+i.rounds,money(plan.ammo)):'');
  }
  sub+=labelrow('交付方式',section==='supply'?(i.id===permit?'绑定账户':'立即放入背包'):'存入空投箱');
  if(i.memory)mem[i.memory]=-1;
 }
 if(price>acc.balance||Object.entries(mem).some(([k,n])=>acc.mem[k]+n<0))return;
 invoice={price,mem,receipt,materials,sold,name,i,section,shipment:['guns','parts','ammo'].includes(section)};
 popup('confirm',section==='members'?'确认升级':price<0?'确认回收':'确认购买',`<div class="orderName">${thumb(i,section)}<strong>${name}</strong></div>${sub}
 ${price?labelrow(price<0?'获得':'花费',money(Math.abs(price))):''}
 ${Object.entries(mem).filter(([,n])=>n).map(([k,n])=>labelrow(k+'色记忆',`${n>0?'+':''}${n} ${gem(k)}`)).join('')}
 ${labelrow('交易后余额',money(acc.balance-price))}
 <div class="actions">${button('close','取消','','outline')}${primary('confirm',section==='members'?'确认升级':price<0?'确认回收':'确认购买')}</div>`);
}
function transact(){
 if(!invoice)return;
 const {price,mem,receipt,materials,sold,name,i,shipment}=invoice;
 if(section!==invoice.section||price>acc.balance||Object.entries(materials||{}).some(([k,n])=>mqty(k)<n)){dismiss();return}
 const target=shipment?acc.crate:acc.bag;
 acc.balance-=price;
 for(const [key,n] of Object.entries(mem))acc.mem[key]+=n;
 for(const [id,n] of receipt)target[id]=(target[id]||0)+n;
 if(materials){
  for(const [k,n] of Object.entries(materials))acc.bag[k]-=n;
  if(section==='members')acc.tiers[i.category]=Number(i.tier[1]);
 }
 for(const [id,n] of Object.entries(sold))acc.sell[id]-=n;
 const details=Object.entries(materials||{}).map(([id,n])=>find(id).name+' ×'+n);
 if(receipt[1])details.push(find(receipt[1][0]).name+' ×'+receipt[1][1]);
 if(shipment)details.push('存入空投箱');
 record(name,-price,mem,details.join('、'));
 dismiss();s.qty=1;draw();
 flash((price<0?`回收完成，获得 ${fmt(-price)} G`:section==='members'?'已解锁 '+i.name:shipment?'已加入空投箱 · '+name:i.id===permit?'军火贸易许可已入账':'已放入背包 · '+name));
}
function record(name,change,mem={},extra='',paidTrip=0){
 acc.log.unshift({name,change,mem,extra,paidTrip,time:new Date().toLocaleTimeString('zh-CN',{hour12:false})})
}
function deliver(){
 if(modal||section!=='sell'||selection?.batch!=='trip'||hiddenStock('trip'))return;
 const current=acc.trip,t=total(current);
 if(!t.qty)return;
 popup('delivery','正在交货并回收',`${labelrow(ico('point')+' 出生点交货区','<span id="seconds">剩余 5 秒</span>','up')}
 <progress aria-label="交货进度" max="5000" value="0"></progress>
 ${labelrow(`本趟全部 ${t.qty} 件`,money(t.sum)+memList(t.mem))}
 ${labelrow('到账后余额',money(acc.balance+t.sum))}
 <p>停留 5 秒后自动到账。中途取消会保留本趟货物。</p>${button('close','取消交货','','outline secondary')}`);
 const start=performance.now();
 const tick=()=>{
  if(modal!=='delivery'||acc.trip!==current||deliveryTimer!==timer)return;
  const ms=performance.now()-start;
  $('progress').value=ms;
  $('#seconds').textContent='剩余 '+Math.max(0,Math.ceil((5000-ms)/1000))+' 秒';
  if(ms<5000)return;
  acc.trip={};acc.balance+=t.sum;
  for(const [color,n] of Object.entries(t.mem))acc.mem[color]+=n;
  record(`交货并回收 · ${t.qty} 件`,t.sum,t.mem,'本趟搜获',t.qty);
  dismiss();resetPage('sell');document.body.classList.remove('focused');draw(true);
  const bonus=Object.entries(t.mem).filter(([,n])=>n).map(([c,n])=>` · ${c}色记忆 +${n}`).join('');
  flash('交货完成 · +'+fmt(t.sum)+' G'+bonus);
 };
 const timer=deliveryTimer=setInterval(tick,80);
}

function showBag(){
 const rows=Object.entries(acc.bag).filter(([,n])=>n).reverse().map(([id,n])=>{
  const i=find(id);return `<div class="bagrow">${thumb(i,i.ammoId?'guns':i.slot?'parts':i.fits?'ammo':'supply')}<b>${i.name}</b><span>×${n}</span>${i.ammoId?button('match','找配件',id,'outline mini'):''}</div>`;
 }).join('');
 popup('bag','背包',`<p class="note">格雷物资即时到账。北方和泰克的实物需开箱领取。</p>${rows||'暂无物品'}`);
}
function showLog(){
 popup('log','交易记录',acc.log.map(e=>`<div class="record"><b>${e.name}</b><small>${e.time}${e.extra?'　'+e.extra:''}</small><span class="${e.change>0?'up':''}">${e.change?(e.change>0?'+':'−')+fmt(Math.abs(e.change))+' G':''}${Object.entries(e.mem).map(([c,n])=>n?`${n>0?'+':''}${n}${gem(c)}`:'').join('')}</span></div>`).join('')||'<p>还没有交易。回收和购买后可在这里核对收支。</p>')
}
function chooseGun(single){
 popup(single?'fits':'choose',single?'适配枪械':'选择枪型',`<label class="query">${ico('search')}<input id="findGun" type="search" placeholder="搜索枪名、枪种或 ID" aria-label="搜索适配枪械"></label>
  <div id="choices"></div>`);
 gunRows('');$('#findGun').focus();
}
function gunRows(query){
 const single=modal==='fits';
 const options=C.guns.filter(i=>(!single||selection.fits.includes(i.id))&&[i.name,i.id,i.category].join(' ').toLowerCase().includes(query.trim().toLowerCase())).sort((a,b)=>priorityOf(a)-priorityOf(b));
 $('#choices').innerHTML=(!single&&!query?button('fit','查看所有枪型','','jump'):'')+(options.map(i=>button(single?'seeGun':'fit',thumb(i,'guns')+`<span>${i.name}</span>`+badge(i)+ico(!single&&s.fit===i.id?'tick':'right'),i.id,'jump')).join('')||'<p>暂无匹配枪型，试试更短的枪名。</p>');
}
function filterPane(){
 let label=section==='members'?'只看可升级':section==='album'?'只看已发现':'只看买得起且已解锁';
 popup('filter','筛选与排序',`<div class="filterOpts">${['默认','低价','高价','档位'].map((v,i)=>button('sortBy',['默认顺序','价格从低到高','价格从高到低','档位优先'][i]+(v===s.sort?ico('tick'):''),v,v===s.sort?'chosen':'')).join('')}</div>
 ${['sell','extras'].includes(section)?'':button('afford',label+`<span class="toggle ${s.afford?'yes':''}"></span>`,'','toggleRow',`aria-pressed="${s.afford}"`)}
 ${primary('close','查看结果 · '+view.length+' 项')}`);
}
function showMember(i){
 const type=i?.fits?.length?i.fits.map(resolveGun).sort((a,b)=>(acc.tiers[a.category]||4)-Number(a.tier[1])-((acc.tiers[b.category]||4)-Number(b.tier[1])))[0].category:i?.category||'步枪';
 const next='T'+Math.max((acc.tiers[type]||4)-1,1);
 const selected=C.members.find(m=>m.category===type&&m.tier===next);
 cross('north','members',selected?.id||'',type)
}
function handle(a,v){
 const i=selection;
 switch(a){
  case 'store':navigate(v);returnTo=null;document.body.classList.remove('focused');draw(true);return;
  case 'tab':if(s.tab===v)return;resetPage(v);break;
  case 'cat':s.cat=v;break;
  case 'clear':resetPage(store==='tech'?'parts':s.tab);s.fit='';break;
  case 'clearFilter':s.sort='默认';s.afford=false;break;
  case 'favOnly':s.fav=!s.fav;break;
  case 'star':acc.fav.has(v)?acc.fav.delete(v):acc.fav.add(v);draw();return;
  case 'filter':filterPane();return;
  case 'sortBy':s.sort=v;s.top=0;draw(true);filterPane();return;
  case 'afford':s.afford=!s.afford;s.top=0;draw(true);filterPane();return;
  case 'select':
   if(v!==s.sel)s.qty=1;
   selection=section==='sell'?view.find(row=>rowKey(row)===v):find(v);
   if(!selection)return;
   s.sel=v;
   document.querySelectorAll('.pick').forEach(b=>{const on=b.dataset.v===v;b.setAttribute('aria-pressed',on);b.parentNode.classList.toggle('picked',on)});
   if(section==='members'&&s.cat!=='全部')draw();
   $('.picked')?.scrollIntoView({block:'nearest'});
   document.body.classList.add('focused');renderDetail();$('.details').scrollTop=0;return;
  case 'pin':s.pin=s.pin?'':i.id;draw();return;
  case 'kit':
   s.kit=v==='yes';
   if(s.afford&&!possible(i)){s.afford=false;flash('起装超出余额，已显示全部价格')}
   draw();$('.picked')?.scrollIntoView({block:'nearest'});return;
  case 'payment':s.payment=v;if(s.afford&&!possible(i))s.afford=false;draw();return;
  case 'recipe':recipe();return;
  case 'restock':dismiss();cross('grey','supply',v,find(v).category);return;
  case 'crate':cratePage();return;
  case 'sendDrop':launchDrop();return;
  case 'digDrop':digDrop();return;
  case 'openDrop':if(modal==='crate'&&acc.flight?.landed)cratePage(true);return;
  case 'receive':collectDrop();return;
  case 'peerPickup':collectDrop(true);return;
  case 'expireDrop':if(modal==='ground'&&acc.flight?.landed){acc.flight.expires=performance.now();tickDrop()}return;
  case 'shopNorth':dismiss();navigate('north');resetPage('guns');s.cat='步枪';returnTo=null;document.body.classList.remove('focused');break;
  case 'quantity':s.qty=Math.min(64,Math.max(1,s.qty+Number(v)));renderDetail();return;
  case 'members':
   if(i.id===permit&&returnTo?.state.tab==='members')back();
   else showMember(i.id===permit?null:i);
   return;
  case 'accessories':cross('tech','parts','','全部',i.id);return;
  case 'ammo':cross('north','ammo',i.ammoId);return;
  case 'permit':cross('grey','supply',permit,'许可');return;
  case 'viewLine':document.body.classList.remove('focused');cross('north','guns','',i.category,'',i.tier);return;
  case 'recycle':cross('grey','sell','');return;
  case 'allStock':{
   const key=rowKey(i);resetPage('sell');s.sel=key;draw(true);
   $('.picked')?.scrollIntoView({block:'nearest'});return;
  }
  case 'sell':resetPage('sell');document.body.classList.remove('focused');break;
  case 'choose':case 'fits':chooseGun(a==='fits');return;
  case 'fit':dismiss();resetPage('parts');s.fit=v;document.body.classList.remove('focused');break;
  case 'match':dismiss();cross('tech','parts','','全部',v);return;
  case 'seeGun':if(modal)dismiss();cross('north','guns',v,resolveGun(v).category);return;
  case 'wallet':popup('wallet','试用账户',labelrow('可用余额',money(acc.balance))+labelrow('外部记忆',memListAll())+labelrow('军火贸易许可',mqty(permit)+' 张')+`<p>回收紫、金、红品质的搜获物，每件得到 1 枚同色记忆，可用于购买泰克配件。</p>`+jump('查看交易记录','log','history'));return;
  case 'bag':showBag();return;
  case 'log':showLog();return;
  case 'buy':ask(v);return;
  case 'confirm':transact();return;
  case 'deliver':deliver();return;
  case 'hide':document.body.classList.remove('focused');$('.picked .pick')?.focus({preventScroll:true});$('.picked')?.scrollIntoView({block:'nearest'});return;
  case 'back':back();return;
  case 'reset':popup('reset','重置试用',`<p>恢复初始余额、材料和货单，清空本次试用的交易与收藏。不会影响游戏。</p><div class="actions">${button('close','取消','','outline')}${primary('restore','确认重置')}</div>`);return;
  case 'restore':clearInterval(flightTimer);dismiss();acc=demo();initializeAlbum();s=acc.pages[store];returnTo=null;document.body.classList.remove('focused');flash('试用账户已重置');break;
  case 'close':dismiss();return;
  default:return;
 }
 s.top=0;draw(true)
}
document.addEventListener('click',e=>{
 const b=e.target.closest('button[data-do]');
 if(b&&!b.disabled){handle(b.dataset.do,b.dataset.v);return}
 if(e.target===$('#sheet')){
  const r=e.target.getBoundingClientRect();
  if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)dismiss()
 }
});
$('#sheet').addEventListener('cancel',e=>{e.preventDefault();dismiss()});
$('#sheet').addEventListener('contextmenu',e=>{
 if(!e.target.closest('button.landedBox'))return;
 e.preventDefault();handle('openDrop');
});
document.addEventListener('input',e=>{
 if(e.target.id==='q'){s.q=e.target.value;s.top=0;draw(true,true)}
 if(e.target.id==='findGun')gunRows(e.target.value)
});
// 触控板合并连续的小位移，快速滚轮一次也只翻一行。尾页从最后一整行倒推。
let wheelAt=-Infinity,wheelSum=0,lastWheel=-Infinity;
$('#rack').addEventListener('wheel',e=>{
 const rack=e.currentTarget;
 if(e.ctrlKey||e.shiftKey||!e.deltaY||rack.scrollHeight<=rack.clientHeight||rack.querySelector('.unlocked'))return;
 const first=rack.querySelector('.card');
 if(!first)return;
 e.preventDefault();
 const now=e.timeStamp,dir=Math.sign(e.deltaY);
 if(now-lastWheel>160||Math.sign(wheelSum)!==dir)wheelSum=0;
 lastWheel=now;
 if(now-wheelAt<130)return;
 wheelSum+=e.deltaMode?dir*32:e.deltaY;
 if(Math.abs(wheelSum)<32)return;
 wheelAt=now;wheelSum=0;
 const stride=first.getBoundingClientRect().height+parseFloat(getComputedStyle(rack).rowGap);
 const row=Math.ceil((rack.scrollTop-1)/stride);
 rack.scrollTo({top:Math.max(0,row+dir)*stride,behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'});
},{passive:false});
document.addEventListener('keydown',e=>{
 if(modal||e.isComposing||e.ctrlKey||e.altKey||e.metaKey)return;
 if(e.target.tagName==='INPUT'){
  if(e.key==='Escape'){e.preventDefault();s.q='';e.target.value='';e.target.blur();draw(true,true)}
  if(e.key==='Enter'&&selection){e.preventDefault();e.target.blur();handle('select',rowKey(selection));$('.picked .pick')?.focus({preventScroll:true})}
  return
 }
 if(e.key==='/'){e.preventDefault();$('#q').focus();$('#q').select()}
 else if(['1','2','3'].includes(e.key))handle('store',Object.keys(stores)[+e.key-1]);
 else if(e.key==='Escape'){
  if(document.body.classList.contains('focused')&&matchMedia('(max-width: 820px)').matches)handle('hide');
  else if(returnTo)back();else if(s.pin)handle('pin');else if(s.q||s.cat!=='全部'||s.fit||s.afford||s.fav||s.sort!=='默认')handle('clear')
 }else if(e.key.startsWith('Arrow')&&view.length&&!e.target.closest('#detail')){
  const cols=getComputedStyle($('#rack')).gridTemplateColumns.split(' ').length;
  const offset={ArrowRight:1,ArrowLeft:-1,ArrowUp:-cols,ArrowDown:cols}[e.key];
  const next=view[view.indexOf(selection)+offset];
  if(next){e.preventDefault();handle('select',rowKey(next));$('.picked .pick').focus({preventScroll:true})}
 }
});
window.addEventListener('hashchange',()=>{let dest=location.hash.slice(1);if(Object.hasOwn(stores,dest))handle('store',dest)});
draw(true);
