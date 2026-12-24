'use strict';
const methods={material:'纯材料',mixed:'材料 + G',g:'纯 G'};
// 离线试用按每游戏刻 50 毫秒换算。落地时刻不受弹窗开关或浏览器调度影响。
const DROP_HEIGHT=90,MS_PER_BLOCK=500,GROUND_MS=6000*50,CALL_Y=73,DIG_STEP=6;
const arrival=f=>f.start+(DROP_HEIGHT+f.depth)*MS_PER_BLOCK;
const groundY=f=>94+f.depth*.8;
const camera=y=>'0 '+(-41+Math.max(0,y-100))+' 320 147';
const crateIcon=sprite(`
.....######.....
...##hwwppp##...
..#hpwhhhpppy#..
.#pyywwhhpyyyt#.
#yyyhwwhhppyyyt#
.###S##SS##S###.
..B.S..SS..S.B..
...BS..SS..SB...
....########....
...#ypSppSpy#...
...#ytSttSty#...
...#ooSwwSoo#...
...#yySppSyy#...
...#ttSttStt#...
...##########...
`);
function pricePlan(gun,mode=s.payment){
 const rows=Object.entries(gun.materials).map(([id,need])=>{
  const item=find(id),unit=item.price/item.qty,have=mqty(id);
  const take=mode==='g'?0:Math.min(need,have);
  return {item,id,unit,need,have,take,missing:Math.max(0,need-have),gap:(need-take)*unit};
 });
 const shortage=rows.some(x=>x.missing),blocked=mode==='material'&&shortage;
 const ammo=s.kit?find(gun.ammoId).price:0, gap=rows.reduce((a,r)=>a+r.gap,0);
 const take=Object.fromEntries(rows.filter(x=>x.take).map(x=>[x.id,x.take]));
 return {rows,blocked,ammo,gap,take,due:gap+ammo,credit:gun.price-gap};
}
function gunPay(gun){
 const t=pricePlan(gun);
 const modes=Object.entries(methods).map(([id,name])=>button('payment',name,id,'outline '+(s.payment===id?'on':''),`aria-pressed="${s.payment===id}"`)).join('');
 const slots=t.rows.map(({id,item,need,have})=>button('recipe',`${thumb(item,'supply')}<small>${item.name.replace('精密构件','精密件').replace('磨制玫瑰石英','玫瑰石英').replace('下界合金碎片','合金碎片')}</small><span class="${have<need?'low':'up'}">${have}/${need}</span>`,id,'mat',`title="${item.name}　背包 ${have} / 需要 ${need}" aria-label="${item.name}，持有 ${have}，需要 ${need}，查看材料"`)).join('');
 const summary=t.blocked?'材料不足 · 去格雷补货':s.payment==='g'?'保留背包材料':t.gap?'缺料补 '+t.gap+' G':'材料已齐';
 const bill=s.kit?'　弹药 +'+t.ammo+' G':'';
 return `<div class="pickPay">${modes}</div>
 <div class="materialBar"><div class="mats">${slots}</div>${button('recipe','<span>材料<br>明细</span>'+ico('right'),'','more','aria-label="材料明细"')}</div>
 <div class="calculation"><span>${summary}${bill}</span><strong>${t.blocked?'':t.due>acc.balance?'还差 '+(t.due-acc.balance)+' G':'应付 '+t.due+' G'}</strong></div>`+
 (t.blocked?primary('recipe','查看缺少的材料'):t.due>acc.balance?primary('recycle','去格雷回收'):primary('buy','加入空投箱 '+money(t.due)));
}
function recipe(){
 const i=selection,t=pricePlan(i);
 const entries=t.rows.map(x=>`<div class="component">
 ${thumb(x.item,'supply')}<div><b>${x.item.name}</b><small>${x.unit} G / 个</small></div>
 <div><b class="${x.missing?'low':'up'}">${x.have} / ${x.need}</b><small>${x.missing?'缺 '+x.missing+' 个':'已备齐'}</small></div>
 <div>${t.blocked?'—':x.gap?money(x.gap):'已抵扣'}</div>
 ${button('restock','补货',x.id,'outline mini',`aria-label="去格雷购买${x.item.name}"`)}</div>`).join('');
 popup('recipe',i.name+' · '+methods[s.payment],`<div class="component labels"><span></span><span>材料</span><span>持有 / 所需</span><span>需付</span></div>${entries}
 ${labelrow('裸枪原价',money(i.price))}${labelrow('材料抵扣',t.blocked?'未凑齐':money(t.credit))}${t.ammo?labelrow('配套弹药 ×'+i.rounds,money(t.ammo)):''}
 ${labelrow('本次应付',t.blocked?'材料不足':money(t.due))}
 ${primary('close','返回商品') }`);
}
let flightTimer;
function boxCount(){return Object.keys(acc.crate).length+Object.keys(acc.flight?.items||{}).length}
function crateButton(){
 return button('crate',crateIcon+'<span>空投箱</span>'+(boxCount()?`<b>${boxCount()}</b>`:''),'','outline bag dispatch','aria-label="查看空投箱"');
}
function crateRows(items){
 return Object.keys(items).sort().map(id=>{
  const n=items[id];
  const i=find(id),type=i.ammoId?'guns':i.slot?'parts':'ammo';
  return `<div class="bagrow">${thumb(i,type)}<b>${i.name}</b><small>${type==='parts'?'泰克':'北方'}</small><span>×${n}</span></div>`;
 }).join('');
}
function landscape(f){
 const floor=f?groundY(f):94;
 const pit=f?.depth?`<g id="pit">
 <defs><pattern id="dirt" width="28" height="12" patternUnits="userSpaceOnUse">
 <rect width="28" height="12" fill="#805330"/><path fill="#543b2a" d="M1 2h5v3H1zM14 7h8v3h-8z"/>
 <path fill="#9e6c45" d="M7 7h5v3H7zM21 0h4v4h-4z"/></pattern></defs>
 <path fill="url(#dirt)" d="M0 106h320v${floor-94}H0zM132 90h56v${floor-85}h-56z"/>
 <rect x="137" y="90" width="46" height="${floor-90}" fill="#34261e" opacity=".8"/>
 <rect x="137" y="${floor}" width="46" height="3" fill="#c58b55"/>
 <path fill="#628534" d="M128 88h9v5h-9zM183 88h9v5h-9z"/></g>`:'';
 const trees=Array.from({length:40},(_,i)=>{
  const x=i<20?i*6:201+(i-20)*6,y=77+(i*23)%9;
  return `<g transform="translate(${x} ${y}) scale(${.44+(i*7%8)/10})"><path d="M-1 0v-13h2V0" fill="#583b29"/><path fill="${['#32534e','#254847','#4c7160'][i%3]}" d="M-7-4v-4h2v-5h2v-6h2v-4h2v4h2v6h2v5h2v4z"/><path d="M-7-5v-3h2v-5h2v-6h2V-5" fill="#c4e257" opacity=".25"/></g>`;
 }).join('');
 return `<svg class="scene" viewBox="${camera(f?.landed?floor:94)}" role="img" aria-label="空投落点预览" shape-rendering="crispEdges">
 <defs><linearGradient id="day" x2="0" y2="1"><stop stop-color="#428ac2"/><stop offset="1" stop-color="#c8edf3"/></linearGradient></defs>
 <path fill="url(#day)" d="M0 -41h320v147H0z"/><path fill="#fff2ba" d="M245 -17h14v14h-14z"/><path fill="#d1eafa" d="M92-16h19v-4h14v-3h10v5h9v6H92zm166 14h15v-6h15v-4h18v8h14v6h-62z"/>
 <g fill="#fff" opacity=".8"><path d="M0 24h14v-4h20v-4h18v6h12v3h21v4H0zM213 33h17v-3h28v-4h9v-4h12v5h24v4h17v5H213zM102 9h11V6h13v3h9v3h-33z"/></g>
 <path fill="#80adbd" d="M0 41h45v7h16v-7h10v-8h12v-6h13v8h9v7h11v8h13v9h54v-5h17v-7h16v-8h11v10h20v8h73v28H0z"/>
 <path fill="#dcf2ed" d="M72 34h11v-7h13v8h9v6H94v-4h-7v5H72z"/>
 <path fill="#598492" d="M0 40h18v8h20v8h33v4h34v5h38v3h36v-6h26v-5h25v-6h30v-6h25v-7h35v49H0z"/>
 <path fill="#47736a" d="M0 64h73v4h34v3h91v-2h26v-5h96v31H0z"/>
 <path fill="#799c4e" d="M0 78h320v28H0z"/>${trees}
 <path fill="#496635" d="M0 89h43v-3h24v5h67v7h56v-7h87v-4h43v19H0z"/>
 <path fill="#adc957" d="M27 93h55v-4h44v-4h60v3h39v4h55v4h-61v4h-32v4h-66v-4H96v-3H27z"/>
 <path fill="#88a23e" d="M86 93h19v2H86zM177 98h12v2h-12zM204 91h24v2h-24zM122 89h9v2h-9zM50 101h22v2H50z"/>
 <path fill="#fff5cf" d="M139 88h10v2h-10zm32 0h10v2h-10zm-40 7h12v2h-12zm46 0h12v2h-12z"/>
 ${!f?'':`
 ${pit}<ellipse id="shadow" cx="160" cy="${floor}" rx="10" ry="2" fill="#34432c" opacity=".6"/>
 <g id="load" transform="translate(160 ${f.landed?floor:94-DROP_HEIGHT*.8})">
 ${f.landed?'':`<g id="silk">
 <path d="M-24-40L-9-15M-9-41l4 26m14-26l-4 26m19-25L9-15" fill="none" stroke="#4f423c"/>
 <path fill="#82362a" d="M-26-38v-8h4v-6h5v-4h7v-3h20v3h7v4h5v6h4v8z"/>
 <path fill="#f6813a" d="M-25-40v-6h4v-5h5v-4h7v-3H9v3h7v4h5v5h4v6z"/>
 <path fill="#fff2cd" d="M-18-40v-8h3v-5h5v-3h6v4h-3v5h-2v7zM18-40v-8h-3v-5h-5v-3h-6v4h3v5h2v7z"/>
 <path fill="#ffb247" d="M-5-50h10v7H-5z"/><path fill="#60271c" d="M-25-39h8v2h-8zm16 0H9v2H-9zm26 0h8v2h-8z"/></g>`}
 <path fill="#281f22" d="M-11-17h22V0h-22z"/><path fill="#af5423" d="M-10-16h20v14h-20z"/>
 <path fill="#ec9d37" d="M-10-16h20v3h-20zm0 5H10v3h-20zm0 5H10v2h-20z"/>
 <path fill="#41535a" d="M-8-17h4V0h-4zm12 0h4V0H4z"/><path fill="#b6cbd0" d="M-7-16h1v13h-1zm12 0h1v13H5z"/>
 <path fill="#ffefae" d="M-3-12h6v5H-3z"/><path fill="#db4635" d="M-2-10h4v1h-4zm1-1h2v3h-2z"/>
 </g>`}</svg>`;
}
function countdown(ms){
 const seconds=Math.max(0,Math.ceil(ms/1000));
 return Math.floor(seconds/60)+':'+String(seconds%60).padStart(2,'0');
}
function cratePage(publicBox=false){
 const now=performance.now(),f=syncDrop(now),landed=f?.landed;
 const status=!f?'待投放':landed?'已落地':'投放中';
 const title=publicBox?(landed?'落地货箱 · 公开领取':'落地货箱 · 已消失'):'空投箱 · '+status;
 const items=f?.items||(publicBox?{}:acc.crate),size=Object.keys(items).length;
 const next=!publicBox&&f&&Object.keys(acc.crate).length;
 const scene=landscape(f)+`<span id="altitude">${f?dropLabel(f,now):publicBox?'落点已清空':'落点预览'}</span>`;
 const horizon=landed&&!publicBox?button('openDrop',scene+'<span class="openHint">右键开箱</span>','','horizon landedBox','aria-label="右键或点击查看落地货箱"'):`<div class="horizon">${scene}</div>`;
 const heading=f?(landed?'公开货箱':'本次投放'):'待投放 · 仅自己可见';
 const notice=f?.notice||(!f&&acc.dropNotice);
 const hint=!f?(publicBox?'':'货箱从头顶 90 格处以每秒 2 格下降，平地用时 45 秒。呼叫后所有人可见，落地后任何人都能领取。'):
  !landed?'所有玩家都能看到空投。货箱触地才收伞，关闭窗口不会中断投放。':
  publicBox?'任何玩家都能领取。领空后货箱立即消失，超时只退回未领取的物品。':
  '靠近货箱，右键或点击查看。任何玩家都能领走物品，5 分钟后余货退回你的待投放清单。';
 const action=publicBox?(landed?primary('receive','全部领取'):primary('crate','返回空投箱')):
  !f?(size?primary('sendDrop','呼叫投放'):primary('shopNorth','去北方兵器')):
  landed?primary('openDrop','查看落地货箱'):button('close','继续逛店','','outline secondary');
 const demoControls=f&&!landed?`<div class="digTrial">
  <span>2 格/秒 · 全程 ${(arrival(f)-f.start)/1000} 秒</span>
  ${button('digDrop','模拟下挖 6 格','','outline mini',canDig(f)?'':'disabled')}</div>`:publicBox&&landed?`<div class="trial">
  <p>离线试用 · 模拟对方只装得下第一种物品</p>
  ${button('peerPickup','模拟他人领取','','outline mini')}${button('expireDrop','模拟超时','','outline mini')}</div>`:'';
 popup(publicBox?'ground':'crate',title,`<div class="dropGrid">
  <section>${horizon}${labelrow(ico('point')+(f?.depth?' 落点 · 下挖 '+f.depth+' 格':' 主世界 · 出生点'),'209 / '+(CALL_Y-(f?.depth||0))+' / 79')}
   ${hint?`<p class="dropHint">${hint}</p>`:''}${demoControls}</section>
  <section class="manifest">
   ${notice?`<p class="dropNotice" role="status">${notice}</p>`:''}
   ${!f&&publicBox?'':`<h3>${heading}　·　${size} 种物品</h3>
   <div class="loads">${crateRows(items)||'<p>购买北方枪弹或泰克配件后，可以在这里一起投放。</p>'}
   ${next?`<h3>下一箱 · 仅自己可见</h3>${crateRows(acc.crate)}`:''}</div>`}
   <div class="dispatchArea">${action}</div>
  </section></div>`);
 if(f&&!landed)animateDrop(f,now);
}
function launchDrop(){
 if(modal!=='crate'||acc.flight||!Object.keys(acc.crate).length)return;
 const start=performance.now();
 acc.flight={items:acc.crate,start,depth:0,landed:false};
 acc.crate={};acc.dropNotice='';
 clearInterval(flightTimer);
 flightTimer=setInterval(tickDrop,50);
 cratePage();
}
function canDig(f){return !f.landed&&CALL_Y-f.depth-DIG_STEP>=-64}
function digDrop(){
 if(modal!=='crate'||!acc.flight)return;
 const f=syncDrop(performance.now());
 if(f&&canDig(f))f.depth+=DIG_STEP;
 cratePage();
}
function endDrop(notice){
 clearInterval(flightTimer);
 acc.flight=null;acc.dropNotice=notice;
 renderHead();
}
function itemSummary(items){
 return Object.entries(items).map(([k,n])=>find(k).name+' ×'+n).join('、');
}
function transfer(items,target){
 for(const [id,n] of Object.entries(items))target[id]=(target[id]||0)+n;
}
// 后台标签页计时器可能暂停。重新查看或领取前先按原定期限处理超时。
function syncDrop(now){
 const f=acc.flight;
 if(!f)return null;
 if(now<arrival(f))return f;
 if(!f.landed){
  f.landed=true;
  f.expires=arrival(f)+GROUND_MS;
  clearInterval(flightTimer);
  flightTimer=setInterval(tickDrop,250);
 }
 if(now>=f.expires){
  transfer(f.items,acc.crate);
  record('空投超时退回',0,{},itemSummary(f.items));
  endDrop('货箱已超时消失，剩余物品已退回购买者的待投放清单。');
  return null;
 }
 return f;
}
function dropLabel(f,now){
 if(f.landed)return '公开领取 · 剩余 '+countdown(f.expires-now);
 const remaining=Math.max(0,arrival(f)-now);
 return `离地 ${Math.ceil(remaining/MS_PER_BLOCK)} 格 · ${Math.ceil(remaining/1000)} 秒`;
}
function animateDrop(f,now){
 // 下挖只降低地面，不改变货箱在世界中的高度或速度。
 const distance=(now-f.start)/MS_PER_BLOCK,y=94+(distance-DROP_HEIGHT)*.8;
 const p=Math.min(1,distance/DROP_HEIGHT),h=1-p;
 const x=160+Math.sin(3.6*Math.PI*p)*h*7;
 $('.scene').setAttribute('viewBox',camera(y));
 $('#load').setAttribute('transform',`translate(${x} ${y}) rotate(${Math.cos(3.6*Math.PI*p)*h*5})`);
 $('#shadow').setAttribute('rx',4+p*9);
}
function tickDrop(){
 if(!acc.flight)return;
 const now=performance.now(),landed=acc.flight.landed,f=syncDrop(now);
 const visible=modal==='crate'||modal==='ground';
 if(!f||landed!==f.landed){
  if(visible)cratePage(modal==='ground');
  else if(!modal)flash(f?'货箱已落地，所有人都能领取':acc.dropNotice);
  return;
 }
 if(!visible)return;
 if(!f.landed)animateDrop(f,now);
 $('#altitude').textContent=dropLabel(f,now);
}
function collectDrop(peer=false){
 if(modal!=='ground')return;
 const f=syncDrop(performance.now());
 if(!f?.landed){cratePage(true);return}
 // 模拟另一名玩家只有少量空间，按游戏中的物品 ID 顺序取第一种。
 const first=Object.keys(f.items).sort()[0];
 const taken=peer?{[first]:f.items[first]}:f.items;
 transfer(taken,peer?acc.peerBag:acc.bag);
 record(peer?'其他玩家领取':'空投签收',0,{},itemSummary(taken));
 if(peer)delete f.items[first];
 if(peer&&Object.keys(f.items).length){
  f.notice='其他玩家已领走 '+itemSummary(taken)+'。';
  renderHead();cratePage(true);return;
 }
 endDrop(peer?'其他玩家已领走 '+itemSummary(taken)+'，货箱已清空。':'已全部放入背包，货箱已清空。');
 cratePage(true);
}
