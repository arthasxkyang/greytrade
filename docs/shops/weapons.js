// 北方兵器 · 原创像素商品图。每张图使用独立像素画布，合并色块后输出内联 SVG。
(() => {
  'use strict';
  const ink = '#0d141e';
  const palette = s => s.split(' ').map(c => '#' + c);
  const steel = palette('1e2b38 364860 556e80 8296a5 b0c6cb e6f3ec');
  const iron  = palette('161f2b 263441 394b5b 5b6b7d 879aa8 c1d3d6');
  const silver= palette('38445b 5e6f81 8fa6b9 bfcdd3 e2ebea fff8e8');
  const wood  = palette('43252a 693529 a7542d ca7636 eda953 ffda86');
  const brass = palette('53352d 945529 c48739 e9ad4f ffdb83 fff3c2');
  const sand  = palette('4c3933 7b5d42 b88b57 d5ab72 e9cd9a ffe5ae');
  const olive = palette('28332c 444d36 707852 909663 bbc38b e8e7b7');
  const jade  = palette('16333c 1d5156 2c8382 5aada5 8ed7bf dbfbd6');
  const red   = palette('441d2b 7c2d30 b53f36 e66837 ff9c52 ffd783');
  const russet= palette('37212a 552d29 82372b ab5737 d28651 f4b376');
  const plum  = palette('351e45 55356a 88528d be7bb1 e8b6df fff1ef');
  const ice   = '#8ef1df';
  const cache = new Map();

  function draw(fullId, category) {
    const id = fullId.split(':').pop();
    const factory = fullId.startsWith('1001:') || fullId.startsWith('create_armorer:');
    const gear = id.endsWith('_a') ? jade : brass;
    const oak = id.endsWith('_a') ? silver : wood;
    const is = (...models) => models.includes(id);

    // 像素坐标以机匣中轴为零线，四周预留空间容纳长枪、光学镜与弯弹匣。
    const W = 256, H = 96, left = 96, top = 40;
    const pixels = Array(W*H);
    let minX = W, minY = H, maxX = 0, maxY = 0;
    function rect(x, y, w, h, c) {
      x += left; y += top;
      if (w <= 0 || h <= 0) return;
      minX = Math.min(minX, x); minY = Math.min(minY, y);
      maxX = Math.max(maxX, x+w); maxY = Math.max(maxY, y+h);
      for (let j = y; j < y+h; j++) pixels.fill(c, j*W+x, j*W+x+w);
    }
    function dot(x,y,c) { rect(x,y,1,1,c); }
    function slab(x,y,w,h,c,cut=1) {
      for (let j=0; j<h; j++) {
        const inset = Math.max(0,cut-Math.min(j,h-1-j));
        rect(x+inset,y+j,w-2*inset,1,c);
      }
    }
    function block(x,y,w,h,p,cut=1) {
      slab(x,y,w,h,p[0],cut);
      slab(x,y,w,h-1,p[2],cut);
      rect(x+cut,y,w-2*cut,1,p[4]);
      if(h>4) {
        rect(x+1,y+1,w-2,1,p[3]);
        rect(x+1,y+h-2,w-2,1,p[1]);
      }
      rect(x+cut,y,Math.ceil((w-2*cut)/4),1,p[5]);
    }
    function pin(x,y,p=steel) {
      rect(x-1,y-1,3,3,p[0]); rect(x-1,y-1,2,2,p[3]);
      dot(x-1,y-1,p[5]); dot(x,y,p[1]);
    }
    function slash(x,y,w,h,slope,p) {
      for(let j=0; j<h; j++) {
        const a=x+Math.round(slope*j);
        rect(a,y+j,w,1,p[0]); rect(a+1,y+j,w-2,1,p[2]);
        rect(a+1,y+j,1,1,p[3]); rect(a+w-2,y+j,1,1,p[1]);
      }
    }
    function cog(x,y,r,p) {
      for (let j=-r; j<=r; j++) {
        const a = Math.round(Math.sqrt(r*r-j*j));
        rect(x-a,y+j,a*2+1,1,j<-r/2?p[5]:j>r/2?p[0]:j<0?p[3]:p[1]);
        if (a>=2) rect(x-a+2,y+j,a*2-3,1,j<-r+2?p[4]:j<0?p[1]:p[2]);
      }
      pin(x,y,p);
    }
    function rib(x,y,n,step,h,p=iron) {
      for (let k=0; k<n; k++) {
        rect(x+k*step,y,1,h,p[0]); rect(x+k*step+1,y,1,h,p[3]);
      }
    }
    function rail(x,y,n,p=iron) {
      rect(x,y+1,n*3,2,p[0]);
      for(let i=0;i<n;i++) {
        rect(x+i*3,y,2,2,p[2]); rect(x+i*3,y,2,1,p[4]);
      }
    }
    function barrel(x,end,thick=4,p=steel) {
      block(x,-1,end-x,thick,p,0);
      rect(x+3,-1,1,thick,iron[1]); rect(end-3,-1,2,thick,iron[0]);
    }
    function tip(x,w=8,h=6,p=iron) {
      const y=1-Math.floor(h/2);
      block(x,y,w,h,p);
      for(let i=x+2;i<x+w-2;i+=3)rect(i,y+1,1,h-3,p[0]);
      rect(x+w-2,y,2,h,steel[1]); rect(x+w-2,y,2,1,steel[4]);
      dot(x,y+1,p[2]);
    }
    function sight(x,y) {
      rect(x,y,2,5,iron[1]); rect(x+1,y+1,2,4,iron[2]);
      rect(x,y,2,1,silver[3]); dot(x+2,y+1,red[4]);
    }
    function optic(x,y,p=steel) {
      block(x,y-5,24,5,p);
      for (const i of [x+4,x+16]) {
        block(i,y-6,4,8,iron); dot(i+2,y-3,p[4]);
      }
      block(x-5,y-7,9,9,p,2); block(x-6,y-6,3,7,iron);
      rect(x-6,y-5,1,4,jade[3]); dot(x-6,y-5,ice);
      block(x+21,y-6,6,7,iron);
      rect(x+23,y-5,1,5,p[3]); block(x+10,y-8,5,4,iron);
      pin(x+12,y-3,p); rect(x+6,y-4,1,2,red[3]);
    }
    function handle(x,y,w,p=iron) {
      slash(x+3,y,4,7,-.5,p); slash(x+w-6,y,4,7,.42,p);
      block(x+1,y,w-3,3,p); rect(x+2,y-1,3,1,p[4]); sight(x+w-6,y-2);
    }
    function trigger(x,y) {
      rect(x,y,2,6,iron[1]); rect(x+1,y+5,12,2,iron[0]);
      rect(x+1,y+5,10,1,steel[3]); rect(x+11,y,2,6,iron[1]);
      slash(x+6,y,3,4,.4,iron); rect(x+8,y+3,2,1,steel[3]);
    }
    function grip(x,y,p=iron,w=9,h=15,bend=.32) {
      slash(x,y,w,h,bend,p);
      for(let j=3; j<h-1; j+=3)rect(x+Math.round(j*bend)+2,y+j,w-4,1,p[1]);
      block(x+Math.round(h*bend)-1,y+h-1,w+2,3,iron);
      pin(x+Math.round((h-4)*bend)+w-3,y+h-4,p);
    }
    function mag(x,y,w,h,bend,p=steel) {
      for(let j=0;j<h;j++) {
        const a=x-Math.round((j/h)**2*bend);
        const lip=j===h-2||j===h-1;
        rect(a-Number(lip),y+j,w+Number(lip)*2,1,p[0]);
        rect(a+1,y+j,w-2,1,j===h-2?p[4]:lip||j<2?p[1]:p[2]);
        if(j>1&&!lip) for(let k=2;k<w-2;k+=4) {
          dot(a+k,y+j,p[1]); dot(a+k+1,y+j,p[3]);
        }
      }
    }
    function walnut(x,y,w,p) {
      for(let j=0;j<w;j++){
        const a=Math.floor(j*5/w);
        const h=Math.min(6+Math.floor(j/2),6+a*2);
        const u=y+Math.max(0,2-a);
        rect(x+j,u,1,h,p[0]);rect(x+j,u,1,h-2,p[1]);
        rect(x+j,u,1,h-4,p[2]);dot(x+j,u,p[4]);
        if (j>2)rect(x+j,u+1,1,2,p[3]);
        if (j%10<7)dot(x+j,u+3+(j%10<4?0:1),p[1]);
        if (a>2 && j%7<=3)dot(x+j,u+7,p[1]);
      }
      block(x+w-2,y-1,4,18,iron);
      pin(x+w-6,y+4,p); pin(x+4,y+4,p);
    }
    function stock(x,y,w,p=iron,kind='slider') {
      if (kind==='wood') {walnut(x,y,w,p);return;}
      if (kind==='open') {
        block(x,y,w,5,p);
        for(let j=0;j<w;j++) {
          let k=y+5+Math.floor(j*9/w);
          rect(x+j,k,1,3,p[0]);dot(x+j,k,p[3]);
        }
        block(x+4,y-1,12,5,iron);
        block(x+w-5,y-1,6,18,p);
        block(x+w,y,3,17,iron); pin(x+2,y+3,p);
        return;
      }
      block(x,y+1,w-6,6,steel);
      const start=kind==='fixed'?0:kind==='fold'?4:9;
      block(x+start,y,w-start,8,p);
      for(let i=0;i<w-start;i++){
        const h=kind==='fixed'?4+Math.floor(i*5/(w-start)):Math.floor(i*10/(w-start));
        rect(x+start+i,y+7,1,h,p[0]);rect(x+start+i,y+7,1,h-2,p[1]);
        if (i>5)rect(x+start+i,y+7,1,Math.min(2,h-2),p[2]);
      }
      block(x+w-3,y,4,18,iron);
      rib(x+w-2,y+4,1,2,10);
      block(x+start+1,y-1,w-start-5,4,p);
      if (kind==='fold')block(x+1,y,4,11,iron);
      if (kind==='slider') {
        block(x+5,y+7,10,4,iron);
        rect(x+5,y+8,7,1,p[2]);
      }
      pin(x+w-8,y+5,p); rect(x+w-11,y+9,5,1,p[0]);
    }
    function piston(x,y,p=gear) {
      block(x-11,y-2,20,5,p);
      rib(x-10,y-1,4,2,2,p);
      cog(x,y,5,p); cog(x,y,3,iron); pin(x,y,p);
      rect(x-2,y-6,5,1,p[3]); rect(x+6,y-2,1,5,p[3]);
      rect(x-2,y+6,5,1,p[1]); rect(x-6,y-2,1,5,p[1]);
      rect(x+6,y-1,4,1,ice); dot(x+8,y-1,jade[3]);
    }

    function receiver(x,y,w,h,p) {
      block(x,y,w,h,p,2);
      rect(x+2,y+3,w-5,1,p[1]);rect(x+3,y+4,w-6,1,p[3]);
      rect(x+3,y+2,w-12,2,p[0]);rect(x+6,y+2,w-17,1,p[1]);
      block(x+w-13,y+1,6,3,steel);
      rect(x+w-5,y+3,3,1,red[3]);dot(x+w-4,y+3,red[4]);
      pin(x+3,y+h-3,p);pin(x+w-6,y+h-3,p);
      rect(x+6,y+h-4,5,1,p[1]);rect(x+11,y+h-4,2,1,p[3]);
    }

    function rifle() {
      const ak=is('ak47','type_81','rpk');
      const scar=id.startsWith('scar');
      const long=is('m16a4','m16a1','fn_fal','hk_g3','sks_tactical','mk14','rpk','spr15hb');
      const hk=is('hk416d','qbz_191','hk_g3');
      const isG=id==='g36k';
      const bull=is('aug','qbz_95');
      const machine=is('m249','fn_evolys','mg_platemag_flywheel');
      const custom=is('rifle_assult_crane','rifle_assult_roller','smg_auto_crank');
      const short=category==='冲锋枪';
      const p=factory?gear:scar?sand:id==='aug'?olive:id==='hk416d'?sand:id==='mk14'?silver:hk?steel:iron;
      const m=ak?(id==='type_81'?russet:wood):factory?oak:is('hk_g3','m16a1')?olive:p;
      const l=short?16:long?36:isG?26:ak?25:hk?32:29;
      const extra=short?10:long?31:hk||scar?11:ak?22:20;
      const end=-l-extra;
      const front=short?9:13;
      const w=short?24:long?36:31;
      const tail=bull?46:34;
      const muzzle=hk||id==='m249'?10:id==='m16a1'?6:8;
      barrel(end,0,ak?3:4); tip(end,muzzle,id==='spr15hb'?8:6,iron);
      if (id==='spr15hb')block(end,-3,20,8,iron);
      if (ak) {
        block(end+9,-2,4,6,iron);
        sight(end+10,-8); slash(end+10,-6,3,6,.7,iron);
        block(-l-5,-4,l+6,4,steel);slash(-l-5,-5,3,6,-.8,steel);
        rect(-l-10,2,6,1,steel[3]);rect(-l-7,-1,2,4,iron[1]);
      } else {
        block(-l-3,-3,6,8,iron);
        if(!scar&&!hk&&!short&&!bull)slash(-l-3,-8,3,7,.55,iron);
        sight(-l-3,-8);
      }
      // 枪托、握把和供弹轮廓。
      if (bull) {
        stock(tail,-4,16,p,'fixed');
        mag(30,5,11,18,5,id==='aug'?sand:steel);
        trigger(0,5);grip(11,4,p,10,17,.35);
        slash(-1,8,4,10,1.5,p);block(10,17,11,5,p);
        if(id==='aug')grip(-18,2,p,7,14,.06);
      } else {
        const kind=ak?(id==='type_81'?'open':'wood'):
          isG||short||id==='mk14'||id==='fn_fal'?'open':scar||machine?'fold':long?'fixed':'slider';
        stock(tail-2,ak?-2:-4,w,ak?m:p,kind);
        trigger(front,6);
        grip(front+10,5,ak?russet:factory?oak:hk?iron:p,short?8:10,short?17:16,.36);
        if (machine||id==='rpk'){
          if(is('rpk','mg_platemag_flywheel')){
            cog(5,14,11,iron);cog(5,14,8,factory?brass:steel);cog(5,14,5,iron);
          } else {
            block(-7,6,23,17,id==='m249'?olive:iron,3);
            block(-9,8,26,4,iron);rib(-4,12,4,5,8,id==='m249'?olive:steel);
            for(let j=0;j<5;j++)block(-7+j*4,5,3,6,brass);
          }
          slash(-l-4,1,4,20,-.53,iron);slash(-l-6,1,3,19,.53,iron);
          block(-l-17,20,7,3,steel);block(-l+2,19,7,3,steel);
        } else {
          const bend=ak?13:short?id==='ump45'?1:6:scar?3:4;
          const magColor=is('m4a1','m16a4','mk18','qbz_191')?steel:isG?russet:iron;
          mag(1,6,front-1,short?23:is('mk14','sks_tactical')?11:ak?22:19,bend,magColor);
          if (custom)block(-2,17,15,3,brass);
        }
      }
      // 前托与机匣。
      if (ak) {
        block(-l,-5,l+2,5,m,2);block(-l-1,0,l+3,6,m);
        for(let i=-l+4;i<-3;i+=5)rect(i,-1,3,2,iron[0]);
        rect(-l+3,3,10,1,m[1]);rect(-l+9,2,6,1,m[4]);
        block(-l-2,-4,3,9,iron);block(-3,-5,4,10,steel);
      } else if (id==='m16a1'||id==='fn_fal'||id==='sks_tactical') {
        block(-l,-3,l+2,8,m,2);
        rib(-l+4,-2,Math.floor((l-6)/3),3,6,m);
        rect(-l+1,3,l,2,m[1]);
      } else {
        block(-l,-5,l+2,11,m,2);
        rect(-l+3,-2,l-5,4,m[1]);
        for(let j=-l+3;j<-5;j+=5) {
          rect(j,-2,3,2,m[0]);rect(j,0,3,1,m[3]);
        }
        if(!isG&&!bull) {
          rail(-l+1,-7,Math.floor(l/3));rail(-l+2,4,Math.floor((l-3)/3));
        }
        if (is('m4a1','hk416d','mk18','mk18_a','smg_auto_crank')) {
          block(-l+7,6,9,3,m);
          slash(-l+8,8,7,10,.12,iron);block(-l+8,17,9,3,iron);
        }
        if (scar||hk) {
          rect(-l+2,2,l-4,2,m[3]);pin(-l+4,2,m);pin(-4,2,m);
        }
      }
      block(-1,0,bull?tail+1:front+3,10,p,2);
      receiver(-1,-5,tail+2,13,p);
      if (bull)block(27,5,17,5,iron);
      if (ak) {
        rect(1,-6,28,2,steel[2]);rect(3,-6,24,1,steel[4]);
        block(0,-8,9,3,iron);rect(19,1,12,1,steel[4]);
        pin(17,2,steel);
        rect(14,3,7,1,iron[0]);rect(20,2,7,1,iron[0]);dot(25,1,red[3]);
        rect(-l+4,-4,7,1,m[4]);rect(-l+14,2,5,1,m[1]);
        if(id==='ak47') {block(33,0,4,8,steel);rect(47,3,8,1,m[3]);}
      } else if (isG||id==='qbz_95'||id==='m16a1'||id==='m16a4'||id==='aug') {
        handle(id==='aug'?8:-3,-11,id==='aug'?20:isG?38:34,p);
        if(id==='aug') {block(3,-14,29,5,olive);block(1,-15,6,7,iron);rect(1,-14,1,4,ice);}
      } else {
        rail(0,-7,Math.floor(tail/3));
        sight(tail-6,-10);
        if (is('spr15hb','mk14'))optic(2,-9);
        if (is('hk416d','qbz_191','m4a1','fn_evolys')) {
          block(9,-12,10,6,iron); block(8,-13,4,7,steel);
          rect(8,-12,1,4,red[3]); pin(15,-9,steel);
        }
      }
      if (machine) {
        block(-21,-10,21,4,iron);rect(-20,-9,1,5,steel[2]);
        rect(-3,-9,1,5,steel[2]);block(23,-7,11,4,steel);
      }
      if(factory) {
        piston(7,0);block(-l+1,-5,3,11,gear);block(-l+6,-5,3,11,gear);
        if (custom) {block(-l-7,-5,l,4,gear);cog(25,2,5,oak);}
        if (id==='rifle_assult_crane')handle(-12,-13,28,brass);
        if (id==='rifle_assult_roller')cog(-12,5,7,brass);
        if (id.startsWith('scar_h'))block(end-5,-3,13,8,gear);
      }
      if (id==='scar_h') {block(end-6,-2,10,6,steel);rect(19,4,6,1,brass[3]);}
      if (id==='m249') {block(4,-11,17,5,olive);rib(5,-10,4,4,2,olive);}
      if (id==='hk_mp5a5')block(-l,-6,10,3,steel);
      if (id==='ump45')handle(-2,-10,30,iron);
      if (id==='vector45') {
        block(-6,1,22,16,sand,3);slash(-4,4,6,13,.35,iron);
        block(-4,1,14,6,iron);rect(1,8,6,1,red[3]);
      }
    }

    function pistol() {
      const wheel=is('taurus943','rhino357','taurus500','pistol_revolver_torque');
      const long=is('taurus500','lonetrail','deagle','deagle_golden','timeless50');
      const p=factory?gear:id==='deagle_golden'?brass:is('taurus943','taurus500','m1911','b93r','timeless50','lonetrail')?silver:is('m9a4','p320')?sand:steel;
      const q=wheel||id==='m1911'||factory?oak:id==='m9a4'?sand:id==='timeless50'?red:iron;
      const l=long?42:wheel?id==='taurus943'?14:22:id==='glock_17'?21:28;
      trigger(2,4);grip(14,3,q,13,22,.39);
      block(10,0,19,7,p);pin(22,4,iron);rect(21,6,3,1,red[3]);
      if (wheel) {
        block(-l,-4,l+6,9,p);
        block(-l+3,3,l+2,4,id==='rhino357'?iron:p);
        rect(-l,-1,l-1,2,p[1]);rib(-l+2,-3,Math.floor((l-3)/6),6,3,p);
        block(-1,-7,25,14,p,3);slash(24,-10,5,10,-.28,iron);
        block(0,-6,15,14,iron,2);block(1,-5,12,12,p);
        for(const y of [-3,1,5]) {rect(3,y,8,2,p[0]);rect(4,y,7,1,p[1]);}
        pin(18,1,p);sight(-l+1,-8);sight(18,-10);
        if(id==='taurus500')block(-l,-5,11,11,iron);
        if(factory)piston(9,0);
      } else {
        block(-l+1,-2,l+24,8,q);
        block(-l,-6,l+29,long?10:9,p,2);
        rect(-l+2,-3,l+17,1,p[1]);block(-2,-6,12,4,iron);
        rect(-1,-5,9,1,steel[4]);
        rib(13,-5,5,3,6,p);sight(-l+3,-8);sight(23,-9);
        rect(12,3,8,1,iron[1]);dot(15,3,red[3]);
        block(-l,-3,2,5,iron);
        if(is('deagle','deagle_golden','lonetrail','timeless50')) {
          block(-l,-7,13,12,p,2);rib(-l+2,-5,3,3,5,p);
          block(-l+10,3,l-11,4,p);
        }
        if(id==='lonetrail')optic(-12,-8,iron);
        if(id==='timeless50') {rect(-l+7,1,21,2,red[3]);block(-l-4,-6,7,13,iron);}
        if(id==='b93r')slash(-16,5,6,12,-.5,iron);
        if(id==='m9a4'||id==='hk_mk23')tip(-l-5,6);
        if(id==='cz75')block(22,24,16,6,iron);
        if(id==='p320')block(18,-11,10,6,iron);
        if(factory) {
          block(-l-3,-4,l+1,6,iron);block(-l-2,-5,5,11,gear);
          piston(3,0);rect(-l+4,0,10,1,ice);
          if (id==='pistol_auto_stress') {cog(-16,4,7,brass);block(16,-12,10,7,wood);}
        }
      }
    }

    function scatter() {
      const dbl=id.startsWith('db_')||id==='shotgun_db_stone';
      const stub=id==='db_short';
      const p=factory?gear:dbl?silver:iron;
      const m=dbl||id==='m870'||factory?oak:steel;
      const end=stub?-34:dbl?-70:-55;
      barrel(end,3,5);block(end+1,3,-end,5,dbl?steel:iron);
      sight(end+3,-4);
      if(dbl) {
        block(end+7,4,-end-7,6,m,2);rect(end+10,6,-end-18,1,m[3]);
        block(-2,-3,23,14,p,3);block(3,0,9,10,m,2);pin(7,4,p);
        slash(17,-7,4,7,-.4,iron);trigger(11,8);
      } else {
        block(end+2,-2,3,11,p);
        block(-36,2,29,9,m,2);rib(-33,3,8,3,6,m);
        receiver(-1,-3,29,12,p);trigger(12,7);
        if(id==='spas_12') {block(-42,-5,38,8,iron);rib(-40,-4,9,4,5,steel);}
        if(id==='aa12') {cog(0,13,10,iron);cog(0,13,7,steel);handle(0,-9,24);}
        if(id==='m1014') {rail(1,-5,8);sight(22,-8);}
      }
      if(stub)grip(19,3,m,11,18,.78);
      else if (dbl||factory||id==='m870') {
        slash(19,1,12,12,.76,m);walnut(25,5,36,m);
      } else {
        grip(23,5,iron,9,16);stock(27,-2,30,iron,id==='aa12'?'fixed':'open');
      }
      if(factory) {
        piston(6,3);block(end,-3,6,13,gear);
        if(id==='shotgun_pump_bearing')cog(-17,5,7,gear);
      }
    }

    function marksman() {
      const old=is('springfield1873','kar98','sniper_semi_m1');
      const heavy=is('m95','m107');
      const p=factory?gear:heavy?steel:iron;
      const m=old||factory?oak:id==='ai_awp'?olive:id==='m700'?sand:p;
      const end=heavy?-78:id==='springfield1873'?-72:-61;
      barrel(end,7,heavy?6:4,steel);
      if(heavy||!old)tip(end-5,heavy?15:9,heavy?11:7,p);
      else sight(end+4,-4);
      block(old?-46:-31,2,old?72:59,old?6:9,m,2);
      receiver(-2,-4,33,12,p);
      trigger(12,7);block(-18,4,30,3,m);rect(-16,5,20,1,m[3]);
      if (old) {
        slash(22,2,13,10,.68,m);walnut(28,6,34,m);
        block(-41,-2,4,11,p);block(-29,-2,4,11,p);
        rect(-27,4,20,1,m[4]);sight(23,-7);
      } else {
        grip(23,7,m,9,15,.37);
        stock(29,-2,35,m,id==='m700'?'fixed':'open');
        mag(0,9,13,heavy?13:9,1,iron);
        rail(-18,-5,16);rib(-25,3,5,4,4,m);
        slash(-29,6,3,16,-.5,iron);slash(-28,6,3,16,.5,iron);
        block(-39,21,7,3,steel);block(-23,21,7,3,steel);
        if(heavy) {
          block(-43,-4,42,10,p);rib(-40,-2,9,4,5,p);
          if(id==='m95')block(31,7,15,11,steel);else handle(-31,-10,22,iron);
        }
      }
      if(id!=='springfield1873'&&id!=='sniper_semi_m1')optic(-6,-7,p);
      if (factory) {piston(4,3);block(-29,-2,4,11,gear);block(end,-3,6,9,gear);}
      if(id==='sniper_semi_clockwork')cog(6,7,10,brass);
    }

    function expansion() {
      if (id.endsWith('_cannon')) {
        const p=is('potato_cannon')?wood:is('sand_cannon')?sand:plum;
        const edge=is('potato_cannon')?brass:is('sand_cannon')?wood:jade;
        grip(10,5,p);trigger(-1,6);
        block(-38,-6,62,16,p,3);
        block(-42,-9,9,22,edge,2);block(-39,-9,2,22,p,0);
        block(-18,-8,6,20,edge);block(20,-6,8,16,edge,3);
        rect(-32,-2,13,2,p[1]);rect(-32,4,13,2,p[1]);
        if (id==='potato_cannon') {
          block(-13,-13,16,9,iron);block(-16,-15,22,5,brass);
          piston(7,1,edge);block(25,0,13,5,iron);
        } else if (id==='chorus_cannon') {
          cog(4,1,10,p);cog(4,1,6,edge);rect(3,-2,2,7,ice);
          slash(-28,-12,6,9,-.4,p);slash(-28,7,6,9,.4,p);
        } else {
          rib(-7,-3,5,4,9,edge);block(-26,-10,22,5,edge);
          cog(19,0,7,p);
        }
        return;
      }
      if (id==='portableflamelauncher') {
        barrel(-44,-2,3);tip(-50,12,9,red);
        block(-31,-3,34,8,iron);rib(-29,-2,8,3,5);
        trigger(4,5);grip(15,4);grip(-23,3,wood);
        block(-4,-5,28,13,steel);block(-1,-12,30,10,red,3);
        rect(4,-12,2,10,steel[1]);rect(21,-12,2,10,steel[1]);
        block(-49,6,29,3,brass);rect(-47,3,2,4,brass[2]);
        cog(9,1,4,brass);return;
      }
      const i=['portableantitankrocketlauncher','portable_rpg_item','portableantiairmissilelauncher',
               'antitankmissilelauncherportable','portable_saclo_smissilelauncher'].indexOf(id);
      if(i<0) {unusual();return;}
      const p=[olive,wood,sand,steel,iron][i];
      const end=-49-i*4;
      const h=14+2*i;
      block(end,-h/2,101+i*4,h,p,3);
      block(end-2,-h/2-2,6,h+4,iron);
      block(44,-h/2-2,10,h+4,iron);
      for(const x of [end+10,-14,21,37])block(x,-h/2-1,4,h+2,steel);
      block(-18,4,40,7,iron);trigger(0,9);grip(11,8);
      rect(-7,-2,10,4,brass[3]);rib(7,-3,3,4,5,p);
      if(i===0)handle(-22,-13,29);
      if(i===1) {block(end-15,-7,17,14,olive,4);block(end-19,-2,6,5,brass);}
      if(i>=2) {
        block(-28,-h/2-8,35,10,iron,2);block(-31,-h/2-7,8,8,steel);
        rect(-31,-h/2-6,1,4,ice);block(-10,-h/2-7,11,6,p);
        if(i===3)grip(-26,7,steel);
        if(i===4) {block(-42,-6,19,12,olive);rect(-39,-3,12,2,red[3]);}
      }
    }
    function unusual() {
      if(id==='uzi') {
        barrel(-24,0);tip(-25,7);stock(18,-2,19,steel,'open');
        block(-17,-6,39,13,steel);block(-19,3,13,8,iron);
        rib(-17,4,4,3,5,iron);sight(-15,-9);sight(18,-9);
        trigger(-5,5);grip(5,4,iron,9,16,.1);mag(8,19,7,12,0);
        rect(-8,-3,20,2,iron[0]);pin(8,1);return;
      }
      if(id==='p90') {
        barrel(-27,1);tip(-30);block(-20,-4,69,12,iron,3);block(30,3,20,16,iron,3);
        handle(-15,-10,20);block(-4,-7,37,5,russet);rib(-1,-6,8,4,2,brass);
        block(-14,15,51,5,iron);slash(-18,5,7,12,.36,iron);
        slash(1,6,7,11,.63,iron);slash(17,6,9,11,.4,iron);
        pin(37,8);block(47,-4,5,23,steel);return;
      }
      if(id==='minigun') {
        for (let k=0;k<4;k++)block(-60,-6+k*5,68,4,k===2?steel:iron,0);
        for (let k of [-59,-44,-17])block(k,-8,6,22,steel);
        block(-6,-10,36,25,steel,3);handle(4,-17,21);
        rib(0,-7,6,4,18);block(5,-3,16,9,iron);rect(8,0,9,2,red[3]);
        grip(28,-4,iron,9,19);block(24,-8,12,7,steel);
        for (let j=0;j<7;j++)block(j*4-10,13+Math.floor(j/2),3,8,brass);
        return;
      }
      if (id==='rpg7'||id==='cannon_40mm_salamander') {
        block(-44,-4,103,10,olive);block(-15,-6,53,14,wood);
        for(let x of [-17,-3,22,35])block(x,-7,5,16,steel);
        grip(-6,5,wood);grip(18,6,iron);trigger(-16,7);
        block(-54,-7,15,16,olive,4);slab(-59,-4,11,10,olive[2],3);
        block(-63,-2,6,5,brass);block(51,-7,10,16,iron);
        block(58,-9,5,20,steel);optic(-20,-8,iron);
        if(factory) {block(-53,-9,38,21,gear);piston(-27,1);cog(11,1,10,brass);}
        return;
      }
      stock(19,-4,24,iron,'slider');grip(12,4,iron);trigger(0,6);
      block(-31,-8,39,18,steel,3);rib(-27,-6,6,5,12);
      receiver(1,-6,19,13,iron);block(-33,-8,5,18,iron);
      handle(-5,-13,20,iron);
      if(factory) {cog(-6,6,15,gear);piston(-6,5);block(-37,-10,10,22,brass);}
    }

    if (/^(?:create|legendary_monsters|mianbaos_modernwarfare):/.test(fullId)) expansion();
    else if (category==='重型武器'||is('minigun','p90','uzi')) unusual();
    else if (category==='狙击枪') marksman();
    else if (category==='手枪') pistol();
    else if (category==='霰弹枪') scatter();
    else rifle();

    // 合并同色像素段，避免在商品网格内生成大量独立节点。
    const paths = new Map();
    function color(i) {
      return pixels[i] || (pixels[i-1]||pixels[i+1]||pixels[i-W]||pixels[i+W] ? ink : '');
    }
    for(let y=minY-1;y<=maxY;y++) {
      for(let x=minX-1;x<=maxX;) {
        const c=color(y*W+x);
        const from=x++;
        if(!c)continue;
        while(x<=maxX && color(y*W+x)===c)x++;
        const dx=x-from;
        paths.set(c,(paths.get(c)||'')+'M'+(from-minX+1)+' '+(y-minY+1)+'h'+dx+'v1h-'+dx+'z');
      }
    }
    let svg='<svg xmlns="http://www.w3.org/2000/svg" aria-hidden="true" width="100%" height="100%" viewBox="0 0 '+(maxX-minX+3)+' '+(maxY-minY+3)+'" preserveAspectRatio="xMidYMid meet" shape-rendering="crispEdges">';
    for (const [c,d] of paths)svg+='<path fill="'+c+'" d="'+d+'"/>';
    return svg+'</svg>';
  }
  window.weaponArt = item => {
    const id = String(item.id||'').replace(/^kit:/,'');
    const key = id+'|'+item.category;
    if(!cache.has(key))cache.set(key,draw(id,item.category));
    return cache.get(key);
  };
})();
