'use strict';
// 在内存中调用原型的实际交易和导航逻辑。布局、素材加载与真实联机需另行验证。
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const elements = new Map();
const node = {
  dataset:{}, setAttribute(key,value) { this[key]=value; },classList: {add() {}, remove() {}, toggle() {}},
  scrollTop: 0, addEventListener(type,handler) { this['on'+type]=handler; }, focus() {}, scrollIntoView() {},
  showModal() { this.open = true; }, close() { this.open = false; },
};
const context = vm.createContext({
  assert, console, location: {hash: ''}, history: {replaceState() {}},
  matchMedia: () => ({matches: false}), addEventListener() {},
  clock:1000,performance:{now:()=>context.clock},setTimeout() {}, clearTimeout() {}, setInterval(fn){return fn}, clearInterval() {},
  document: {
    body: {dataset: {}, classList: node.classList},
    addEventListener() {}, querySelectorAll: () => [],
    querySelector(key) {
      if (!elements.has(key)) elements.set(key, {...node});
      return elements.get(key);
    },
  },
});
context.window = context;
for (const file of ['catalog.js', 'art.js', 'weapons.js', 'supply.js', 'shop.js']) {
  const filename = path.join(__dirname, '../docs/shops', file);
  vm.runInContext(fs.readFileSync(filename, 'utf8'), context, {filename});
}

function check() {
  let icons = 0, trades = 0, unavailable = 0;
  for (const [group, rows] of Object.entries(C)) {
    for (const item of rows) {
      const {id, price, category, memory, tier} = item;
      const icon = art(item, group);
      assert.match(icon, /<(svg|span)\b/, id);
      assert.doesNotMatch(icon, /NaN|undefined|Infinity/, id);
      icons++;
      acc = demo();
      acc.balance = 10000;
      acc.tiers = Object.fromEntries(types.map(type => [type, 1]));
      for (const key of [iron, diamond, permit]) acc.bag[key] = 2000;
      store = group === 'parts' ? 'tech' : ['supply', 'finds'].includes(group) ? 'grey' : 'north';
      s = acc.pages[store];
      section = group === 'finds' ? 'sell' : group;
      resetPage(section);s.payment='g';
      if (group === 'finds') acc.sell = {[id]: 1};
      if (group === 'members' && item.previous !== '默认') acc.tiers[category] = Number(tier[1]) + 1;
      if(group==='finds')draw(true);
      handle('select',group==='finds'?'sell|'+id:id);
      const before = mqty(id), memories = {...acc.mem};
      handle('buy', 'one');
      if (!item.available || item.previous === '默认') {
        assert(!possible(item) && !invoice, id);
        if (!item.available) unavailable++;
        continue;
      }
      const cost = group === 'finds' ? -price : price;
      assert(possible(item), id);
      assert.equal(invoice?.price, cost, id);
      handle('confirm');
      handle('confirm'); // 连续确认不能扣两次。
      assert.equal(acc.balance, 10000 - cost, id);
      assert.equal(acc.log.length, 1, id);
      if (memory) memories[memory] += group === 'finds' ? 1 : -1;
      assert.deepEqual(acc.mem, memories, id);
      if (group === 'members') {
        assert.equal(acc.tiers[category], Number(tier[1]), id);
        for (const key of [iron, diamond, permit]) {
          const amount = key === iron ? item.iron : key === diamond ? item.diamond : item.permit;
          assert.equal(mqty(key), 2000 - amount, id);
        }
      } else if (group === 'finds') assert.equal(acc.sell[id], 0, id);
      else if (['guns','ammo','parts'].includes(group)) {
        assert.equal(mqty(id),before,id);
        assert.equal(acc.crate[id],item.qty,id);
      } else assert.equal(mqty(id), before + item.qty, id);
      trades++;
    }
  }
  assert.deepEqual([icons, trades, unavailable], [342, 318, 23]);

  handle('store', 'north');
  handle('restore');
  const ak = find('tacz:ak47');
  s.payment='g';acc.balance = 300;
  handle('select', ak.id);
  assert(possible(ak));
  handle('kit', 'yes');
  assert(!possible(ak));
  assert(card(ak).includes(money(324)));
  handle('afford');
  assert(!view.includes(ak));
  handle('close');
  acc.balance = 324;
  handle('sortBy', '低价');
  handle('close');
  assert(view.includes(ak) && view.every((x, n) => !n || view[n - 1].pack <= x.pack));
  handle('select', ak.id);
  handle('buy');
  handle('confirm');
  assert.equal(acc.balance, 0);
  assert.equal(acc.crate[ak.ammoId], ak.rounds);
  assert.equal(mqty(ak.ammoId),0);
  for(const gun of C.guns){
    handle('restore');acc.tiers[gun.category]=1;s.cat='全部';draw();
    handle('select',gun.id);
    for(const id of Object.keys(gun.materials))acc.bag[id]=0;
    handle('payment','material');handle('buy');assert(!invoice);
    handle('payment','mixed');handle('buy');assert.equal(invoice.price,gun.price);handle('close');
    Object.assign(acc.bag,gun.materials);
    const [id]=Object.keys(gun.materials);acc.bag[id]-=1;
    handle('buy');assert.equal(invoice.price,find(id).price/find(id).qty);handle('close');
    acc.bag[id]++;
    handle('payment','material');handle('buy');assert.equal(invoice.price,0);handle('confirm');
    assert.equal(acc.crate[gun.id],1);
    for(const id of Object.keys(gun.materials))assert.equal(mqty(id),0);
  }
  const sheet=()=>$('#sheet').innerHTML;
  const ammo='create_armorer:rbapb';
  function order(kit=false){
    handle('restore');handle('select',ak.id);
    if(kit)handle('kit','yes');
    handle('buy');assert.equal(invoice.price,kit?156:128);
    handle('confirm');handle('crate');
    assert.match(sheet(),/仅自己可见/);
    assert.doesNotMatch(sheet(),/运输机|轻量货箱|dropStyle|id="load"/);
    handle('close');handle('sendDrop');assert(!acc.flight);
    handle('crate');handle('sendDrop');
    assert.match(sheet(),/所有玩家/);assert.match(sheet(),/id="silk"/);
    assert.match(sheet(),/离地 90 格 · 45 秒/);assert.match(sheet(),/模拟下挖 6 格/);
    assert.equal(acc.flight.expires,undefined);
  }
  order();
  const airborne=acc.flight;
  handle('sendDrop');handle('openDrop');handle('receive');handle('peerPickup');handle('expireDrop');
  assert.equal(modal,'crate');assert.equal(acc.flight,airborne);assert.equal(mqty(ak.id),0);
  handle('close');handle('tab','ammo');handle('select',ammo);handle('buy');
  assert.equal(invoice.price,8);handle('confirm');assert.equal(acc.crate[ammo],10);
  clock+=44999;handle('crate');assert(!acc.flight.landed);assert.match(sheet(),/id="silk"/);
  clock++;tickDrop();assert(acc.flight.landed);
  assert.match(sheet(),/公开领取 · 剩余 5:00/);assert.doesNotMatch(sheet(),/id="silk"/);
  assert.match(sheet(),/id="load"/);assert.match(sheet(),/下一箱 · 仅自己可见/);
  handle('close');clock+=15000;handle('crate');
  assert.match(sheet(),/剩余 4:45/);assert.match(sheet(),/landedBox/);
  let rightClick=false;
  $('#sheet').oncontextmenu({target:{closest:q=>q==='button.landedBox'},preventDefault(){rightClick=true}});
  assert(rightClick);assert.equal(modal,'ground');assert(!sheet().includes(find(ammo).name));
  assert.doesNotMatch(sheet(),/下一箱|仅自己可见/);
  handle('receive');handle('receive');handle('peerPickup');tickDrop();
  assert.equal(mqty(ak.id),1);assert.equal(mqty(ammo),0);
  assert.equal(acc.crate[ammo],10);assert.equal(acc.flight,null);
  assert.doesNotMatch(sheet(),/id="load"|id="silk"|data-do="receive"/);
  handle('crate');handle('sendDrop');handle('close');clock+=45000;tickDrop();
  assert.equal(modal,'');handle('crate');handle('openDrop');handle('peerPickup');handle('receive');
  assert.equal(acc.peerBag[ammo],10);assert.equal(mqty(ammo),0);
  assert.equal(acc.flight,null);assert.equal(boxCount(),0);assert.doesNotMatch(sheet(),/id="load"/);

  // 中途下挖只移动地面，货箱仍按每秒 2 格下降。直到触地才收伞并开始回收倒计时。
  order();clock+=20000;tickDrop();assert.equal($('#altitude').textContent,'离地 50 格 · 25 秒');
  const transform=$('#load').transform;
  handle('digDrop');assert.equal($('#load').transform,transform);
  assert.match(sheet(),/离地 56 格 · 28 秒/);assert.match(sheet(),/全程 48 秒/);
  assert.match(sheet(),/id="pit"/);assert.match(sheet(),/209 \/ 67 \/ 79/);
  clock+=25000;tickDrop();assert(!acc.flight.landed);assert.equal($('#altitude').textContent,'离地 6 格 · 3 秒');
  assert.match($('#load').transform,/translate\(160 94\)/);handle('openDrop');assert.equal(modal,'crate');
  clock+=2999;tickDrop();assert(!acc.flight.landed);assert.equal(acc.flight.expires,undefined);
  clock++;tickDrop();assert.match(sheet(),/公开领取 · 剩余 5:00/);
  assert.equal(acc.flight.expires-clock,300000);assert.doesNotMatch(sheet(),/id="silk"|模拟下挖/);
  assert.match(sheet(),/translate\(160 98\.8\)/);handle('digDrop');assert.equal(acc.flight.depth,6);
  handle('openDrop');clock+=299999;handle('receive');assert.equal(mqty(ak.id),1);

  order();handle('digDrop');clock+=47000;handle('digDrop');
  assert.equal(acc.flight.depth,12);assert.match(sheet(),/全程 51 秒/);
  assert.match(sheet(),/离地 8 格 · 4 秒/);assert.match(sheet(),/209 \/ 61 \/ 79/);
  handle('close');clock+=3999;handle('crate');assert(!acc.flight.landed);
  clock++;handle('digDrop');assert(acc.flight.landed);assert.equal(acc.flight.depth,12);
  handle('close');clock+=299999;handle('crate');assert.match(sheet(),/剩余 0:01/);
  handle('openDrop');clock++;handle('receive');assert.equal(mqty(ak.id),0);
  assert.equal(acc.crate[ak.id],1);assert.equal(acc.flight,null);
  console.log('90 格恒速空投通过。平地 45 秒、下挖 6 格 48 秒、再挖 6 格 51 秒，触地后 5 分钟回收。');

  // 公开领取只拿走实际装下的部分。超时与领取同刻时，剩余物品只合并一次。
  order(true);const first={...acc.flight.items};
  const [taken,left]=Object.keys(first).sort();
  handle('close');handle('buy');handle('confirm');
  assert.deepEqual(acc.crate,first);
  clock+=45000;handle('crate');handle('openDrop');handle('peerPickup');
  assert.deepEqual(acc.peerBag,{[taken]:first[taken]});
  assert.deepEqual(acc.flight.items,{[left]:first[left]});assert.match(sheet(),/其他玩家已领走/);
  handle('close');clock+=299999;handle('crate');handle('openDrop');
  assert.match(sheet(),/剩余 0:01/);
  clock++;handle('receive');handle('expireDrop');tickDrop();tickDrop();
  assert.equal(acc.flight,null);assert.match(sheet(),/超时消失/);assert.doesNotMatch(sheet(),/id="load"/);
  assert.deepEqual(acc.crate,{[taken]:first[taken],[left]:2*first[left]});
  assert.equal(mqty(taken)+mqty(left),0);
  assert.equal(acc.log.filter(row=>row.name==='空投超时退回').length,1);
  handle('crate');handle('sendDrop');clock+=45000;tickDrop();handle('openDrop');
  handle('expireDrop');handle('expireDrop');handle('receive');
  assert.equal(acc.flight,null);assert.deepEqual(acc.crate,{[taken]:first[taken],[left]:2*first[left]});
  handle('crate');handle('sendDrop');handle('close');clock+=345001;
  handle('crate');assert.equal(acc.flight,null);assert.match(sheet(),/待投放 · 仅自己可见/);
  assert.deepEqual(acc.crate,{[taken]:first[taken],[left]:2*first[left]});
  assert.equal(acc.log.filter(row=>row.name==='空投超时退回').length,3);
  handle('close');

  handle('restore');
  handle('tab', 'members');
  handle('cat', '手枪');
  handle('select', 'member:pistol:T3');
  assert(!listing(selection).includes('升级材料'));
  handle('viewLine');
  assert.equal(view.length, 7);
  assert(view.every(g => g.tier === 'T3' && g.category === '手枪'));
  handle('back');
  assert.equal(selection.id, 'member:pistol:T3');
  handle('restore');
  handle('cat', '手枪');
  handle('select', 'tacz:deagle');
  handle('members');
  assert(!listing(selection).includes('购买军火贸易许可'));
  acc.bag[permit] = 0;
  assert(listing(selection).includes('购买军火贸易许可'));
  handle('permit');
  assert.equal(selection.id, permit);
  handle('members');
  assert.equal(selection.id, 'member:pistol:T1');
  handle('back');
  assert.equal(selection.id, 'tacz:deagle');
  assert.equal(s.cat, '手枪');

  handle('store','grey');handle('restore');
  assert.deepEqual(Object.keys(stores.grey.tabs),['sell','supply','album']);
  assert.equal(selection.batch,'trip');
  assert.match($('#detail').innerHTML,/交货并回收 · 5 秒/);
  assert.doesNotMatch($('#filters').innerHTML,/待交货/);
  assert.match($('#filters').innerHTML,/回收[\s\S]+class="subnav"[\s\S]+工业[\s\S]+物资[\s\S]+图鉴/);
  assert.equal(($('#filters').innerHTML.match(/class="subnav"/g)||[]).length,1);
  assert.doesNotMatch($('#rack').innerHTML,/class="batch/);
  assert.match($('#rack').innerHTML,/待交 ×1/);assert.match($('#rack').innerHTML,/可收 ×1/);
  const old={...acc.sell};
  handle('deliver');
  const aborted=deliveryTimer;
  clock+=4999;aborted();
  assert.equal(acc.balance,2680);handle('close');clock++;aborted();
  assert.equal(total(acc.trip).qty,6);assert.equal(acc.log.length,0);
  handle('deliver');const paid=deliveryTimer;handle('deliver');
  assert.equal(deliveryTimer,paid);
  clock+=5000;aborted();assert.equal(acc.balance,2680);
  paid();paid();handle('deliver');assert.equal(modal,'');
  assert.equal(acc.balance,3488);assert.deepEqual(acc.mem,{紫:8,金:4,红:3});
  assert.equal(acc.log.length,1);assert.equal(acc.log[0].change,808);
  assert.equal(acc.log[0].mem.红,1);
  assert.equal(total(acc.trip).qty,0);assert.deepEqual(acc.sell,old);
  assert.match($('#receipt').innerHTML,/6 件已到账/);
  assert.doesNotMatch($('#rack').innerHTML,/可收 ×/);assert.equal(selection.batch,'sell');
  handle('restore');
  const same='greytrade:find/dossier';
  acc.sell={[same]:2};s.q='档案';draw(true);
  assert.equal(view.length,2);assert.equal(selection.batch,'trip');
  handle('select','sell|'+same);assert.equal(selection.units,2);handle('deliver');assert.equal(modal,'');
  handle('buy','one');handle('confirm');assert.equal(acc.sell[same],1);
  assert.equal(acc.trip[same],1);handle('select','trip|'+same);
  handle('buy','all');assert(!invoice);handle('deliver');assert.equal(modal,'');
  assert.match($('#detail').innerHTML,/查看本趟全部货物/);
  handle('allStock');assert.equal(s.q,'');assert.equal(selection.batch,'trip');
  handle('deliver');clock+=5000;deliveryTimer();
  assert.equal(acc.sell[same],1);assert.equal(acc.balance,2680+720+808);
  handle('buy','all');handle('confirm');assert.equal(view.length,0);
  assert.equal(acc.balance,2680+1440+808);assert.equal(acc.mem.红,5);
  assert.match($('#rack').innerHTML,/货物已结清/);
  console.log('侧栏筛选、连续货架、交货中断、整趟到账 808 G 和红色记忆 1、同名往期货物隔离及旧回调拒绝通过。');
  const shotgun = performanceStats(find('tacz:m870'));
  assert.match(shotgun, /整发伤害.*?36</);
  assert.match(shotgun, /每发 9 枚弹丸/);
  handle('store', 'tech');
  handle('tab', '弹匣');
  const mods = view.filter(i => i.category === '弹药改装');
  assert.equal(mods.length, 5);
  for (const mod of mods) assert.match(listing(mod), /安装槽位.*?弹匣</);
  console.log('78 枪材料与混付、空投撤伞、公开右键开箱、在途分箱、分次领取、领空消失和超时退回合并通过。三店自检通过，342 项图标、318 项交易、23 项禁售、起装筛选、跨店返回、霰弹伤害与改装槽位。');
}
vm.runInContext('(' + check.toString() + ')()', context, {filename: __filename, lineOffset: 32});
