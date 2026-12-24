'use strict';
const methods={material:'纯材料',mixed:'材料 + G',g:'纯 G'};
const drops={
 chute:{name:'降落伞箱',time:8000,info:'橙白伞减速，落地后本人开箱。'},
 plane:{name:'运输机投放',time:12000,info:'运输机从上空飞过，在目标点投下伞箱。'},
 beacon:{name:'轻量货箱',time:6000,info:'信标指示落点，货箱垂直下降。'}
};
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
 return Object.entries(items).map(([id,n])=>{
  const i=find(id),type=i.ammoId?'guns':i.slot?'parts':'ammo';
  return `<div class="bagrow">${thumb(i,type)}<b>${i.name}</b><small>${type==='parts'?'泰克':'北方'}</small><span>×${n}</span></div>`;
 }).join('');
}
function landscape(style,preview){
 const trees=Array.from({length:40},(_,i)=>{
  const x=i<20?i*6:201+(i-20)*6,y=77+(i*23)%9;
  return `<g transform="translate(${x} ${y}) scale(${.44+(i*7%8)/10})"><path d="M-1 0v-13h2V0" fill="#583b29"/><path fill="${['#32534e','#254847','#4c7160'][i%3]}" d="M-7-4v-4h2v-5h2v-6h2v-4h2v4h2v6h2v5h2v4z"/><path d="M-7-5v-3h2v-5h2v-6h2V-5" fill="#c4e257" opacity=".25"/></g>`;
 }).join('');
 return `<svg class="scene" viewBox="0 -41 320 147" role="img" aria-label="空投落点预览" shape-rendering="crispEdges">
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
 <g id="signal"><path fill="#ffce49" opacity=".3" d="M156 24h8v70h-8z"/><path fill="#ffed8a" d="M159 24h2v70h-2z"/></g>
 <ellipse id="shadow" cx="160" cy="94" rx="10" ry="2" fill="#34432c" opacity=".6"/>
 <g id="plane" fill="#23384a" visibility="${preview&&style==='plane'?'visible':'hidden'}" transform="translate(227 -15)"><path d="M-33-9h6l6 7h22l-6-10h7l11 10h10l7 4-1 3H8l-8 10h-7l5-10h-23l-8-4z"/><path fill="#afc1b9" d="M-22-2h44l5 3h-48z"/><path fill="#ff9b32" d="M-18-2h5v7h-5z"/></g>
 <g id="load" transform="translate(160 ${preview?50:94})">
 <g id="silk" visibility="${preview&&style!=='beacon'?'visible':'hidden'}">
 <path d="M-24-40L-9-15M-9-41l4 26m14-26l-4 26m19-25L9-15" fill="none" stroke="#4f423c"/>
 <path fill="#82362a" d="M-26-38v-8h4v-6h5v-4h7v-3h20v3h7v4h5v6h4v8z"/>
 <path fill="#f6813a" d="M-25-40v-6h4v-5h5v-4h7v-3H9v3h7v4h5v5h4v6z"/>
 <path fill="#fff2cd" d="M-18-40v-8h3v-5h5v-3h6v4h-3v5h-2v7zM18-40v-8h-3v-5h-5v-3h-6v4h3v5h2v7z"/>
 <path fill="#ffb247" d="M-5-50h10v7H-5z"/><path fill="#60271c" d="M-25-39h8v2h-8zm16 0H9v2H-9zm26 0h8v2h-8z"/></g>
 <path fill="#281f22" d="M-11-17h22V0h-22z"/><path fill="#af5423" d="M-10-16h20v14h-20z"/>
 <path fill="#ec9d37" d="M-10-16h20v3h-20zm0 5H10v3h-20zm0 5H10v2h-20z"/>
 <path fill="#41535a" d="M-8-17h4V0h-4zm12 0h4V0H4z"/><path fill="#b6cbd0" d="M-7-16h1v13h-1zm12 0h1v13H5z"/>
 <path fill="#ffefae" d="M-3-12h6v5H-3z"/><path fill="#db4635" d="M-2-10h4v1h-4zm1-1h2v3h-2z"/>
 </g></svg>`;
}
function cratePage(){
 const f=acc.flight,style=f?.style||acc.drop,plan=drops[style],items=f?.items||acc.crate,filled=Object.keys(items).length>0;
 let buttons=Object.entries(drops).map(([id,mode])=>button('dropStyle',mode.name,id,'outline '+(id===style?'on':''),`aria-pressed="${id===style}"`)).join('');
 const status=f?(f.landed?'已落地':'投放中'):'待投放';
 popup('crate','空投箱 · '+status,`<div class="dropGrid">
 <section><div class="horizon">${landscape(style,!f)}<span id="altitude">${f?status:'落点预览'}</span></div>
 ${labelrow(ico('point')+' 主世界 · 出生点','209 / 73 / 79')}
 ${f?'':`<div class="dropStyles">${buttons}</div>`}
 <p>${f?.landed?'已抵达呼叫时的位置。靠近箱子，领取你的物品。':plan.info+'　预计 '+plan.time/1000+' 秒。'}</p></section>
 <section class="manifest"><h3>${f?'本次投放':'待装运'}　·　${Object.keys(items).length} 种物品</h3><div class="loads">${crateRows(items)||'<p>箱子还是空的。购买北方枪弹或泰克配件后，在这里一起投放。</p>'}</div>
 ${f&&Object.keys(acc.crate).length?`<h3>下一箱</h3>${crateRows(acc.crate)}`:''}
 <div class="dispatchArea">${f?f.landed?primary('receive','开箱领取'):primary('sendDrop','投放中…','',true):filled?primary('sendDrop','呼叫投放'):primary('shopNorth','去北方兵器')}</div></section></div>`);
 if(f&&!f.landed)tickDrop();
}
function launchDrop(){
 if(acc.flight||!Object.keys(acc.crate).length)return;
 acc.flight={style:acc.drop,items:acc.crate,start:performance.now(),landed:false};
 acc.crate={};
 clearInterval(flightTimer);
 flightTimer=setInterval(tickDrop,60);
 cratePage();
}
function tickDrop(){
 const f=acc.flight;if(!f||f.landed)return;
 const elapsed=Math.max(0,performance.now()-f.start),time=drops[f.style].time;
 if(elapsed>=time){
  f.landed=true;clearInterval(flightTimer);
  if(modal==='crate')cratePage();else flash('空投箱已落地，请开箱领取');
  return;
 }
 if(modal!=='crate')return;
 const fly=f.style==='plane',lead=fly?4000:0,p=Math.max(0,(elapsed-lead)/(time-lead)),h=1-p;
 const x=160+(f.style==='beacon'?0:Math.sin(3.6*Math.PI*p)*h*7);
 const attr=(id,k,v)=>$('#'+id).setAttribute(k,v);
 attr('plane','visibility',fly&&elapsed<8000?'visible':'hidden');
 attr('plane','transform',`translate(${-50+elapsed*210/4000} -15)`);
 attr('load','visibility',elapsed>=lead?'visible':'hidden');
 attr('load','transform',`translate(${x} ${94-63*h}) rotate(${f.style==='beacon'?0:Math.cos(3.6*Math.PI*p)*h*5})`);
 attr('silk','visibility',f.style==='beacon'?'hidden':'visible');
 attr('shadow','rx',4+p*9);
 $('#altitude').textContent=(elapsed<lead?'运输机进场':`高度 ${Math.ceil(48*h)} 格`)+' · '+Math.ceil((time-elapsed)/1000)+' 秒';
}
function collectDrop(){
 const f=acc.flight;if(!f?.landed)return;
 for(const [id,n] of Object.entries(f.items))acc.bag[id]=mqty(id)+n;
 record('空投签收',0,{},Object.entries(f.items).map(([k,n])=>find(k).name+' ×'+n).join('、'));
 acc.flight=null;dismiss();draw();showBag();
}
