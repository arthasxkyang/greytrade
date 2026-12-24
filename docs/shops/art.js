'use strict';
// 每个字符为一个像素，按同色连续区段合并成路径，只在载入时构建一次。
const paints={
 '#':'#201920',w:'#fff9d0',h:'#ffeb8c',p:'#ffcc49',y:'#de8a30',t:'#a45627',o:'#713921',z:'#43242a',
 W:'#faffff',S:'#a6c4d2',B:'#546078',c:'#6ffff6',C:'#20bec5',L:'#1c698a'
};
function sprite(rows,cls='ico',palette=paints){
 const lines=rows.trim().split(/\s+/), paths={};
 lines.forEach((row,y)=>{
  for(const {0:run,index:x} of row.matchAll(/([^.])\1*/g)){
   const color=palette[run[0]];
   if(color)paths[color]=(paths[color]||'')+`M${x} ${y}h${run.length}v1h-${run.length}z`;
  }
 });
 return `<svg class="${cls}" aria-hidden="true" shape-rendering="crispEdges" viewBox="0 0 ${lines[0].length} ${lines.length}">`+
  Object.entries(paths).map(([color,d])=>`<path fill="${color}" d="${d}"/>`).join('')+'</svg>';
}
const starPixels=`
 .......##.......
 ......#ww#......
 ......#ww#......
 .....#wyyw#.....
 .#####wyyw#####.
 #wwwwwyyyywwwww#
 .#wwyyyyyyyyww#.
 ..#wwyyyyyyww#..
 ...#wyyyyyyw#...
 ...#wyyyyyyw#...
 ..#wwyyyyyyww#..
 ..#wyywwwwyyw#..
 ..#www####www#..
 ..#ww#....#ww#..
 ..###......###..
 ................`;
const icons={
 grey:sprite(`
 ................
 ..############..
 .#hhhhhphhhphp#.
 #hpyyyyyyyyyytz#
 #wytytyyyytyytz#
 #pytto####ottot#
 #oooo#hwwp#oooo#
 ######pppy######
 #hppp#p##y#pppy#
 #ytto#pyyt#ottt#
 #ytoy#yttt#yoty#
 #yotyt####tytot#
 #tyyytooooyyyto#
 #oooooooooooooz#
 .##############.
 ................`),
 north:sprite(`
 ####........####
 #WWS#......#SWW#
 #SWWS#....#SWWS#
 #BSWWS#..#SWWSB#
 .#BSWWS##SWWSB#.
 ..#BSWW#SWWSB#..
 ...#BS#SWWSB#...
 ..####SWWSB###..
 .#wp#SWWSB#ppw#.
 .#yp#WWSB#S#py#.
 ..#ppWSB#BSpp#..
 ..#yhpp##pphy#..
 .#oo#hp##ph#oo#.
 #wp#.#y##y#.#pw#
 #py#..#..#..#yp#
 .##..........##.`),
 tech:sprite(`
 .........####...
 ........#pwwh#..
 .......#ph#WWc#.
 ......#ph#WcccC#
 .....#ph#WccCLB#
 ....#tphy#cCLLB#
 ...#w#tyht#LLB#.
 ..#pht#typt##y#.
 ..#yopy#tytyt#..
 .#w#yyot#ttt#...
 .#ph#otyo###....
 #t#yp#ot#.......
 #yo#yt##........
 .#to##..........
 ..##............
 ................`),
 bag:sprite(`
 .....######.....
 ....#yooooz#....
 ...##z####z##...
 ..#tyyyyyyyyt#..
 ..#yttotttoty#..
 ..#yozoooozot#..
 ..#to#hwwp#to#..
 .##oo#y##y#oo##.
 #yt#o######o#ty#
 #to#tyyyyyyt#ot#
 #to#yooooooy#ot#
 #oo#oyytttyo#oo#
 #oo#otyootto#oo#
 .##zooooooooz##.
 ...##########...
 ................`,'ico',{...paints,y:'#db8540',t:'#9d4c28',o:'#743627'}),
 star:sprite(starPixels,'ico',{'#':paints['#'],w:'currentColor'}),
 saved:sprite(starPixels,'ico',{'#':'#502602',w:'#fff59c',y:'#ffbb1b'})
};
const wings=sprite(`
 ............##............
 ...........#ww#...........
 ########..#whhw#..########
 #wwwwwww##whyyhw##wwwwwww#
 .#hppppp#whyooyhw#ppppph#.
 ..#yyyt#phyo##oyhp#tyyy#..
 ...####tyyo#WW#oyyt####...
 ...#whhh#yo#cc#oy#hhhw#...
 ....#pypy#y#CC#y#pypy#....
 .....###y#ty##yt#y###.....
 ......#phh#tyyt#hhp#......
 .......#yy#tyyt#yy#.......
 ........###tyyt###........
 ...........#tt#...........
 ...........#tt#...........
 ............##............`,'crest');
function crest(){return wings}
const gold=sprite(`
 .....######.....
 ...##wwpppp##...
 ..#wwpppppppy#..
 .#wwppppppppyy#.
 .#wppoooooopty#.
 #wpppppooppppty#
 #wpppppooppppty#
 #ppppppooppppty#
 #ppppppooppppty#
 #ppppppooppppty#
 #ypppooooooptty#
 .#ypppppppptty#.
 .#ypppppppttty#.
 ..#ytttttttty#..
 ...##yyyyyy##...
 .....######.....`,'coin', {...paints,p:'#ffdb4b',o:'#b96818',t:'#f9a326'});
function coin(){return gold}

const glyphs={
 grid:'M1 1h6v6H1zM9 1h6v6H9zM1 9h6v6H1zM9 9h6v6H9z',
 book:'M1 2h6v1h2V2h6v11h-5v1H6v-1H1zM3 4v7h4V5H6V4zM9 5v6h4V4h-3v1z',
 scope:'M7 0h2v2h2v1h2v2h1v2h2v2h-2v2h-1v2h-2v1H9v2H7v-2H5v-1H3v-2H2V9H0V7h2V5h1V3h2V2h2zM5 4v1H4v6h1v1h6v-1h1V5h-1V4zM7 7h2v2H7z',
 rounds:'M3 1h2v2h1v2h1v7H1V5h1V3h1zM1 13h6v2H1zM10 3h2v2h1v2h1v5H8V7h1V5h1zM8 13h6v2H8z',
 gun:'M1 4h6V2h3v2h5v2h-4v2H9v3H7V8H5v2H4v2H1V9h1V7H1z',
 muzzle:'M1 6h4V4h10v8H5v-2H1zM7 6v4h2V6zM11 6v4h2V6z',
 grip:'M2 2h12v3h-3v8h-1v1H5v-2h1V5H2z',
 butt:'M1 3h3v1h6v1h5v3H9v1H7v1H5v2H3v1H1z',
 laser:'M1 5h7v6H1zM9 7h7v2H9z',
 magazine:'M3 1h9v5h1v4h1v3h-3v1H7v-2H6v-2H5V7H4V4H3zM5 3v2h5V3z',
 search:'M4 1h6v1h2v2h1v6h-1v1h1v1h1v1h1v1h1v2h-2v-1h-1v-1h-1v-1h-1v-1h-1v1H4v-1H2v-2H1V4h1V2h2zM4 3v1H3v6h1v1h6v-1h1V4h-1V3z',
 filter:'M1 4h7V2h5v2h2v2h-2v2H8V6H1zM9 4v2h3V4zM1 10h2V8h5v2h7v2H8v2H3v-2H1zM4 10v2h3v-2z',
 compare:'M1 4h10V3h-1V1h2v1h1v1h1v1h1v2h-1v1h-1v1h-1v1h-2V7h1V6H1zM15 10H5V9h1V7H4v1H3v1H2v1H1v2h1v1h1v1h1v1h2v-2H5v-1h10z',
 lock:'M5 1h6v1h1v1h1v4h1v8H2V7h1V3h1V2h1zM6 3v1H5v3h6V4h-1V3zM7 9v4h2V9z',
 history:'M5 1h6v1h2v1h1v2h1v6h-1v2h-1v1h-2v1H5v-1H3v-1H2v-2H1V5h1V3h1V2h2zM5 3v1H4v1H3v6h1v1h1v1h6v-1h1v-1h1V5h-1V4h-1V3zM7 4h2v4h2v2H7z',
 reset:'M5 1h6v1h2v1h1v2h1v6h-1v2h-1v1h-2v1H5v-1H3v-1H2v-2h2v1h1v1h6v-1h1v-1h1V5h-1V4h-1V3H5v1H4v1H3v1h4v2H1V2h2v1h1V2h1z',
 back:'M6 2h3v1H8v1H7v1H6v1H5v1h10v2H5v1h1v1h1v1h1v1h1v1H6v-1H5v-1H4v-1H3v-1H2V9H1V7h1V6h1V5h1V4h1V3h1z',
 down:'M2 5h1v1h1v1h1v1h1v1h1v1h2V9h1V8h1V7h1V6h1V5h1v3h-1v1h-1v1h-1v1h-1v1H9v1H7v-1H6v-1H5v-1H4V9H3V8H2z',
 right:'M5 2h3v1h1v1h1v1h1v1h1v1h1v2h-1v1h-1v1h-1v1H9v1H8v1H5v-1h1v-1h1v-1h1v-1h1V9h1V7H9V6H8V5H7V4H6V3H5z',
 tick:'M1 7h2v2h2v2h1V9h2V7h2V5h2V3h3v2h-1v2h-2v2h-2v2H8v2H6v1H4v-2H2v-2H1z',
 close:'M2 2h3v2h2v2h2V4h2V2h3v3h-2v2h-2v2h2v2h2v3h-3v-2H9v-2H7v2H5v2H2v-3h2V9h2V7H4V5H2z',
 plus:'M7 2h2v5h5v2H9v5H7V9H2V7h5z',minus:'M2 7h12v2H2z',
 point:'M5 1h6v1h2v2h1v5h-2v2h-1v2H9v2H7v-2H5v-2H4V9H2V4h1V2h2zM6 4v4h4V4z',
 permit:'M1 2h14v12H1zM3 4v8h10V4zM4 5h8v2H4zM4 9h5v2H4z',
 empty:'M1 2h14v12H1zM3 4v2h10V4zM3 8v4h10V8H9v2H7V8z'
};
function ico(name,solid=false){
 if(name==='star'&&solid)return icons.saved;
 return icons[name]||`<svg aria-hidden="true" class="ico" shape-rendering="crispEdges" viewBox="0 0 16 16"><path fill-rule="evenodd" fill="currentColor" d="${glyphs[name]}"/></svg>`;
}
const hues={紫:'#ca99ff',金:'#ffd36d',红:'#ff7770',蓝:'#84c7ff',绿:'#69e3ae',灰:'#b8c9d7',T0:'#ff9188',T1:'#f2bd6b',T2:'#c9a7ff',T3:'#81c7e6'};
function gem(h){
 return `<svg class="gem" aria-hidden="true" shape-rendering="crispEdges" viewBox="0 0 14 16" style="color:${hues[h]}">
 <path fill="#241d2a" d="M5 0h4v2h2v2h2v8h-2v2H9v2H5v-2H3v-2H1V4h2V2h2z"/>
 <path fill="currentColor" d="M5 2h4v2h2v1h1v6h-2v2H8v1H6v-1H4v-2H2V5h1V4h2z"/>
 <path fill="#fff" opacity=".74" d="M5 2h3v2H5v3H3V4h2z"/>
 <path fill="#000" opacity=".33" d="M9 4h2v1h1v6h-2v2H8v1H6v-3h2V9h1z"/></svg>`
}
// 目录和详情共用图集，按商品 ID 与槽位选择图块。
const salvage=['recorder','gears','binoculars','core','gold_watch','radio','spindle','sight','crown','chalice','dossier','gyro','flask','gauge','board','quantum'];
const like={bearing:'gears',relay:'board',cipher_radio:'radio',pitot:'spindle',tin:'flask',scope:'sight',watch:'gold_watch',altimeter:'gauge',idol:'chalice',clock:'gauge',computer:'board',cipher:'sight',route:'recorder',model:'gyro',jewels:'crown'};
const seedFor=s=>Array.from(s).reduce((a,c)=>(a*31+c.charCodeAt())%104729,3);
function art(item,kind){
 if(kind==='guns'||kind==='extras')return weaponArt(item);
 const key=item.id.split('/').pop(),index=salvage.indexOf(like[key]||key);
 if(index>=0&&kind!=='supply')return `<span class="relic" style="background-position:${index%4*100/3}% ${Math.floor(index/4)*100/3}%"></span>`;
 const n=seedFor(item.id),tech=item.id.startsWith('create_')||item.id.startsWith('1001:');
 let svg='';
 const [k,d,m,l,h]=tech?['#110f15','#55362b','#ad6b40','#efae61','#ffe5ab']:['#080d17','#26303b','#485a6c','#8496a8','#d2e0e4'];
 const a=['#f9ae4a','#50c2d4','#e87755','#ffd26f','#a7cc9b'][n%5];
 const r=(x,y,w,z,c)=>{svg+=`<rect x="${x}" y="${y}" width="${w}" height="${z}" fill="${c}"/>`};
 const p=(path,c)=>{svg+=`<path fill="${c}" d="${path}"/>`};
 const shade=(x,y,w,z,b=m,c=l)=>{
  r(x,y,w,z,k);r(x+1,y+1,w-2,z-2,d);r(x+1,y+1,w-2,Math.max(1,z-4),b);r(x+1,y+1,w-2,1,c);
 };
 function round(x,y,w,z,glass=false){
  r(x,y+2,w,z-4,k);shade(x+1,y,w-2,z,glass?'#338a9b':m,glass?'#88f1fd':l);
  if(glass){
   r(x+2,y+3,w-4,z-6,'#1b4a62');r(x+2,y+3,2,z-7,'#40aabd');r(x+3,y+2,1,3,'#dbfeff');
  }else{
   r(x+2,y+3,w-4,1,h);r(x+2,y+z-4,w-4,1,d);
  }
 }
 if(item.slot && !item.id.includes("ammo_mod") && !item.id.includes('bayonet')){
  let tile=0;
  if(item.slot==='瞄具'){
   if(/scope/.test(item.id))tile=tech?6:/mk5hd|8x|98k/.test(item.id)?5:/acog|elcan|1873/.test(item.id)?4:7;
   else tile=tech?2:/552|exp3|uh1/.test(item.id)?3:/sight_t[12]|srs|okp7|acro/.test(item.id)?1:0;
  }else tile=({'枪口':item.name.includes('消音')?8:9,'握把':n%2?10:11,'枪托':n%2?12:13,'激光':14,'弹匣':15})[item.slot];
  return '<span class="relic optical" style="background-position:'+tile%4*100/3+'% '+Math.floor(tile/4)*100/3+'%"></span>';
 }else if(item.id.includes('bayonet')){
  p('M3 19l19-6h14v8H11z',h);r(14,18,24,2,l);shade(35,10,4,15);shade(39,14,19,7)
 }else if(kind==='ammo'||item.id.includes('ammo_mod')||key==='case'){
  for(let j=0;j<3;j++){
   let x=18+j*10,y=j===1?3:6;
   p(`M${x} ${y+10}l3-10h2l3 10z`,'#bd6843');r(x+3,y+2,1,8,'#ffb485');
   shade(x,y+10,8,16,n%3?'#d5953d':'#c24942','#ffde76');r(x+2,y+12,2,10,'#ffdc89');r(x,y+23,8,1,'#885123')
  }
 }else if(kind==='members'||item.id.includes('permit')){
  shade(14,5,36,25,'#d6a661','#fff3bf');r(17,9,29,16,'#815532');r(18,10,27,14,'#ffe4a6');
  if(kind==='members'){r(15,6,34,3,hues[item.tier]);for(let i=0;i<4-Number(item.tier[1]);i++)r(21+i*5,11,3,3,'#906034')}
  for(let i=0;i<2;i++)r(21,16+i*3,12-2*i,1,'#865333');
  p('M37 25l-1 8 5-3 5 3-2-11z','#b93d32');round(35,16,12,11);r(39,18,4,6,'#ffc459');r(38,20,6,2,'#fff2b5')
 }
 else{
  let color= /金锭|黄铜/.test(item.name)?'#eaa448':/钻石|黏液|珍珠/.test(item.name)?'#4dd4cf':/铜|火|红石/.test(item.name)?'#d36944':/铁|钢|锌|银/.test(item.name)?'#abbacb':a;
  if(item.name==='钢锭')color='#596984';
  if(item.name==='黄铜锭')color='#cc873a';
  if(item.name==='金锭')color='#ffd43a';
  if(item.name==='精密构件'||item.name==='齿轮'){
   shade(15,9,34,17,'#936030','#f6d679');
   for(const [x,y,size] of [[26,13,8],[40,21,6]]){
    const brass=size===8?'#ffc154':'#bbd1e1';
    r(x-3,y-size-2,6,2*size+4,k);r(x-size-2,y-3,2*size+4,6,k);
    r(x-size,y-size,2*size,2*size,k);r(x-size+2,y-size+2,2*size-4,2*size-4,brass);
    r(x-2,y-2,4,4,k);r(x-size+2,y-size+2,2*size-4,2,'#fff3b5')
   }
  }else if(/锭|合金|板|银币|铜币|碎片/.test(item.name)){
   for(let i=0;i<2;i++){
    const x=9+8*i,y=16-9*i;
    p(`M${x} ${y+7}l9-7h22l4 9-9 7H${x}z`,k);
    p(`M${x+2} ${y+7}l8-6h20l2 8-7 5h-22z`,color);
    p(`M${x+2} ${y+7}l8-6h20l-6 6z`,'#ffffff80');r(x+4,y+7,19,1,'#ffffea');
    p(`M${x+23} ${y+8}l7-6 2 6-9 6z`,'#21142855')
   }
  }else if(/钻石|水晶|珍珠|黏液|泪|石英|粉/.test(item.name)){
   p('M15 14l8-9h18l8 9-17 18z',k);p('M17 14l7-8h16l7 8-15 16z',color);
   p('M17 14h30L32 30z','#0004');p('M25 14l7-8 7 8-7 14z','#fff6');p('M17 14l7-8h8l-7 8z','#fff8')
  }else{
   p('M17 9l15-6 15 6v17l-15 7-15-7z',k);p('M18 10l14-6 14 6v15l-14 6-14-6z',color);
   p('M18 10l14-6 14 6-14 6z','#fff6');p('M32 16l14-6v15l-14 6z','#0005');
   for(let i=0;i<11;i++)r(20+(i*7+n)%21,12+(i*5+n)%13,3,2,i%2?'#fff4':'#0004');
  }
 }
 return `<svg viewBox="0 0 64 36" width="100%" height="100%" aria-hidden="true" shape-rendering="crispEdges">${svg}</svg>`
}
