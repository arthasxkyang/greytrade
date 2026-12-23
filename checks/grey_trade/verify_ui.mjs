// 使用实际发行页的内联脚本复核交易逻辑。仅对可信的本地构建运行，不依赖浏览器或外部模块。
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';

const file = process.argv[2] ?? new URL('../../outputs/steam-181/grey-trade/三店试用.html', import.meta.url);
const html = readFileSync(file, 'utf8');
const scripts = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)];
assert.equal(scripts.length, 1);

// 只模拟页面用到的元素、动态 ID 和确认框，保留页面自身的渲染与交易函数。
const nodes = new Map();
function register(markup) {
  const ids = [...markup.matchAll(/\bid="([^"]+)"/g)].map(m => m[1]);
  for (const id of ids) nodes.set(id, {
    open: false, textContent: '', content: '', children: [],
    showModal() { assert(!this.open); this.open = true; },
    close() { this.open = false; },
    get innerHTML() { return this.content; },
    set innerHTML(value) {
      this.children.forEach(key => nodes.delete(key));
      this.content = value;
      this.children = register(value);
    },
  });
  return ids;
}
register(html.slice(0, scripts[0].index));
const get = id => nodes.get(id) ?? null;
const app = runInNewContext(scripts[0][1] + `
  ;({D, reset, go, sample, settle, sellOne, recycle, buy, advance, get state(){return state},
    openAt(j, point) { atRoom(j); Math.random = () => point; openBoxes(1); }})
`, {document: {getElementById: get}, window: {scrollTo() {}}});
const {D, reset, go, sample, settle, sellOne, recycle, buy, advance} = app;
assert.equal(D.version, '0.4');
assert.equal(D.lootVersion, '0.2');
assert(html.includes('归航贸易 ' + D.version));
assert.equal(D.finds.length, 36);
assert.equal(D.attachments.length, 126);
assert.equal(new Set(D.attachments.map(a => a.id)).size, 126);
assert.deepEqual([...new Set(D.attachments.map(a => a.tier))].sort(), [0, 1, 2, 3]);
const empty = {紫: 0, 金: 0, 红: 0};
const snapshot = () => JSON.stringify({...app.state, seen: [...app.state.seen]});
function wallet(g, memory = empty) {
  assert.equal(app.state.cash, g);
  assert.deepEqual({...app.state.memory}, memory);
}
function order(action, allowed = true) {
  const before = snapshot();
  action();
  assert.equal(snapshot(), before, '确认前账户或货物被修改');
  assert.equal(get('ask').open, allowed, '确认框状态不符合预期');
  if (!allowed) return;
  get('accept').onclick();
  assert(!get('ask').open);
  const after = snapshot();
  get('accept').onclick?.();
  assert.equal(snapshot(), after, '重复确认导致重复结算');
}

// 命中各物品的权重区间，分别经历安全撤离与阵亡。只有回收时才入账。
for (const [i, f] of D.finds.entries()) {
  const j = D.rules.findIndex(r => r.ppm?.[i] > 0);
  const lower = D.rules[j].ppm.slice(0, i).reduce((a, b) => a + b, 0);
  for (const death of [false, true]) {
    reset();
    const s = app.state;
    app.openAt(j, (lower + 0.5) / 1e6);
    assert.equal(s.pending[i], 1);
    wallet(0);
    order(recycle, false);
    order(() => sellOne(i), false);
    assert(!get('side').innerHTML.includes('sellOne('));
    settle(death);
    assert.equal(s.pending[i], 0);
    assert.equal(s.settled[i], 1);
    assert(get('side').innerHTML.includes('sellOne(' + i + ')'));
    assert(get('status').textContent.includes('全价回收 ' + f.price + ' G'));
    const settled = snapshot();
    settle(death);
    settle(!death);
    assert.equal(snapshot(), settled, '重复结束行程改变了货单');
    wallet(0);
    order(() => sellOne(i));
    wallet(f.price, Object.hasOwn(empty, f.color) ? {...empty, [f.color]: 1} : empty);
    assert.equal(s.settled[i], 0);
    assert(s.seen.has(i));
    order(() => sellOne(i), false);
    order(recycle, false);
  }
}

// 示例货单回收后，四个槽位各换一件。两条路径都应留下同样的余额。
const parts = ['tacz:sight_coyote', 'tacz:laser_compact', 'tacz:extended_mag_3', 'tacz:stock_militech_b5'];
for (const death of [false, true]) {
  reset();
  sample();
  settle(death);
  wallet(0);
  assert.equal(app.state.seen.size, 3);
  assert.match(get('side').innerHTML, /全部回收\s*\+1,136 G/);
  order(recycle);
  wallet(1136, {紫: 1, 金: 1, 红: 1});
  settle(true);
  order(recycle, false);
  go(2);
  for (const id of parts) {
    const index = D.attachments.findIndex(a => a.id === id);
    assert(D.attachments[index].guns.includes('tacz:m4a1'));
    order(() => buy('attachments', index));
    assert.equal(app.state.items[id], 1);
  }
  wallet(716);
}

// 每款两件随撤离结算、一件随阵亡结算，另留一件待撤。先取消再确认。
reset();
app.state.pending.fill(2);
settle(false);
app.state.pending.fill(1);
settle(true);
app.state.pending.fill(1);
const beforeCancel = snapshot();
recycle();
get('ask').close();
get('accept').onclick();
assert.equal(snapshot(), beforeCancel);
order(recycle);
wallet(D.finds.reduce((total, f) => total + 3 * f.price, 0), {紫: 18, 金: 18, 红: 18});
assert(app.state.pending.every(n => n === 1));
assert(app.state.settled.every(n => !n));
order(recycle, false);

// 用这笔回收款跨店逐档兑换，检查三个余额相互独立且返回格雷后仍然保留。
go(2);
let cash = app.state.cash;
const balance = {...app.state.memory};
for (const [tier, color] of ['红', '金', '紫', ''].entries()) {
  const i = D.attachments.findIndex(a => a.tier === tier);
  const a = D.attachments[i];
  order(() => buy('attachments', i));
  cash -= a.price;
  if (color) balance[color]--;
  wallet(cash, balance);
  assert.equal(app.state.items[a.id], 1);
}
go(0);
wallet(cash, balance);
assert(app.state.pending.every(n => n === 1));

// 逐项用独立的档位映射核对价格、错色拒付和原始 AttachmentId 发货。
for (const [i, a] of D.attachments.entries()) {
  reset();
  const color = ['红', '金', '紫', ''][a.tier];
  assert.equal(a.memory, color, a.id);
  assert(Number.isInteger(a.price) && a.price > 0, a.id);
  const s = app.state, purchase = () => buy('attachments', i);
  s.cash = a.price - 1;
  Object.assign(s.memory, {紫: 2, 金: 3, 红: 4});
  order(purchase, false);
  s.cash = a.price;
  if (color) {
    s.memory[color] = 0;
    order(purchase, false);
    s.memory[color] = 1;
  } else Object.assign(s.memory, empty);
  const expected = {...s.memory};
  if (color) expected[color]--;
  order(purchase);
  wallet(0, expected);
  assert.deepEqual({...s.items}, {[a.id]: 1});
  s.cash = a.price * 3;
  Object.assign(s.memory, {紫: 3, 金: 3, 红: 3});
  order(purchase);
  wallet(2 * a.price, {紫: 3, 金: 3, 红: 3, ...(color ? {[color]: 2} : {})});
  assert.equal(s.items[a.id], 2);
}

// 旧的许可、升级、整套起装仍然只使用原定货币和物资。
reset();
const s = app.state, reserve = {紫: 2, 金: 1, 红: 1};
Object.assign(s.memory, reserve);
s.cash = 480;
const gun = D.guns.findIndex(g => g.type === 'shotgun' && g.tier === 3 && g.price === 96);
const level = D.levels.findIndex(l => l.type === 'shotgun' && l.tier === 3);
go(1);
order(() => buy('guns', gun, true), false);
order(() => advance(level), false);
go(0, '许可');
order(() => buy('goods', D.goods.findIndex(g => g.category === '许可')));
go(1, '会员');
order(() => advance(level));
order(() => advance(level), false);
assert.deepEqual([s.iron, s.diamond, s.permits, s.levels.shotgun], [48, 2, 0, 3]);
go(1);
order(() => buy('guns', gun, true));
wallet(0, reserve);
assert.equal(s.items[D.guns[gun].id], 1);
assert.equal(s.items[D.guns[gun].ammo], 12);
go(2);
wallet(0, reserve);
reset();
wallet(0);
console.log('页面脚本已通过 36 款搜获物的撤离与阵亡全价回收、跨行程整单、三色货单四件兑换、126 款配件逐项扣款、重复确认与会员起装回归。');
