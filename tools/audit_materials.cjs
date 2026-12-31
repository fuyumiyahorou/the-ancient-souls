#!/usr/bin/env node
// Run with Node.js 20+ from any directory. No generated data, game or network needed.
'use strict';
const fs = require('node:fs'), path = require('node:path');
const root = path.resolve(__dirname, '..');
const version=fs.readFileSync(path.join(root,'gradle.properties'),'utf8').match(/^mod_version=(\d+\.\d+\.\d+)\s*$/m)[1];
const doc = path.join(root, 'docs/MATERIALS-'+version+'.md');
const ns = 'the_ancient_souls', res = 'src/main/resources/', src = 'src/main/java/dev/theancientsouls/';
const read = p => fs.readFileSync(path.join(root,p), 'utf8').replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n');
const json = p => JSON.parse(read(p));
const java = p => read(src+p+'.java');
const files = dir => fs.readdirSync(path.join(root,dir), {recursive:true}).map(s=>s.replaceAll('\\','/')).sort();
const tr = json(res+'assets/'+ns+'/lang/zh_cn.json');
const workshop = json(res+'data/'+ns+'/workshop/defaults.json');
const split = s=>s.trim().split(/\s+/);
const strings = s=>Array.from(s.matchAll(/"([\w.]+)"/g),m=>m[1]);
const uniq = a=>[...new Set(a)];
const short = s=>s.replace(ns+':','').replace('minecraft:','');
const code = s=>'`'+s+'`';
const required = (src, re) => {
  const m = src.match(re);
  if (!m) throw Error('源码结构已变化，需要复查 '+re);
  return m[1];
};
const names = {};
function dictionary(s) {
  const a=split(s);
  if(a.length%2) throw Error(s);
  for(let i=0;i<a.length;i+=2) names[a[i]]=a[i+1];
}
dictionary([
  'amethyst_shard 紫水晶碎片 apple 苹果 baked_potato 烤马铃薯 bamboo 竹子 blackstone 黑石 blaze_powder 烈焰粉 blaze_rod 烈焰棒 bone 骨头 book 书 bowl 碗 bread 面包 breeze_rod 旋风棒 brown_mushroom 棕色蘑菇 cactus 仙人掌 calcite 方解石 campfire 营火 carrot 胡萝卜 carrot_on_a_stick 胡萝卜钓竿 chain 锁链 charcoal 木炭 chorus_fruit 紫颂果 clay_ball 黏土球 cobbled_deepslate 深板岩圆石 cobblestone 圆石',
  'cooked_beef 牛排 cooked_chicken 熟鸡肉 cooked_cod 熟鳕鱼 cooked_mutton 熟羊肉 cooked_porkchop 熟猪排 cooked_rabbit 熟兔肉 cooked_salmon 熟鲑鱼 copper_ingot 铜锭 dandelion 蒲公英 diamond 钻石 dispenser 发射器 dried_kelp 干海带 echo_shard 回响碎片 egg 鸡蛋 elytra 鞘翅 emerald 绿宝石 enchanted_book 附魔书 ender_pearl 末影珍珠 feather 羽毛 fire_charge 火焰弹 flint 燧石 ghast_tear 恶魂之泪 glass_bottle 玻璃瓶 glow_berries 发光浆果 glowstone_dust 荧石粉 goat_horn 山羊角 gold_block 金块 gold_ingot 金锭 gold_nugget 金粒 golden_carrot 金胡萝卜 heavy_core 沉重核心 honey_bottle 蜂蜜瓶 honeycomb 蜜脾',
  'iron_ingot 铁锭 iron_nugget 铁粒 kelp 海带 lapis_lazuli 青金石 leather 皮革 logs 原木类 magma_cream 岩浆膏 mossy_cobblestone 苔石 nautilus_shell 鹦鹉螺壳 nether_star 下界之星 nether_wart 下界疣 netherite_ingot 下界合金锭 netherite_upgrade_smithing_template 下界合金升级模板 obsidian 黑曜石 oxeye_daisy 滨菊 planks 木板类 poppy 虞美人 potion 药水 prismarine_crystals 海晶砂粒 prismarine_shard 海晶碎片 pumpkin 南瓜 purpur_block 紫珀块 quartz 下界石英 rabbit_foot 兔子脚 rabbit_hide 兔子皮 redstone 红石粉 slime_ball 黏液球 snowball 雪球 spider_eye 蜘蛛眼 spire_armor_trim_smithing_template 尖塔盔甲纹饰模板 stick 木棍 stone_tool_materials 石质工具材料 string 线 sugar 糖 sugar_cane 甘蔗 sweet_berries 甜浆果 tripwire_hook 绊线钩 turtle_scute 海龟鳞甲 warped_fungus 诡异菌 warped_fungus_on_a_stick 诡异菌钓竿 wheat 小麦 wheat_seeds 小麦种子 wool 羊毛类',
  'c:ingots/copper 铜锭类 c:ingots/iron 铁锭类 c:ingots/tin 锡锭类 long_fire_resistance 延长抗火 long_night_vision 延长夜视 long_slow_falling 延长缓降 long_strength 延长力量 strong_strength 力量Ⅱ strong_regeneration 再生Ⅱ',
  'bane_of_arthropods 节肢杀手 blast_protection 爆炸保护 efficiency 效率 feather_falling 摔落缓冲 fire_aspect 火焰附加 fire_protection 火焰保护 frost_walker 冰霜行者 infinity 无限 knockback 击退 looting 抢夺 power 力量 protection 保护 respiration 水下呼吸 sharpness 锋利 smite 亡灵杀手 unbreaking 耐久',
  'bow 弓 crossbow 弩 fishing_rod 钓鱼竿 brush 刷子 flint_and_steel 打火石 trident 三叉戟 mace 重锤 shears 剪刀 shield 盾牌 turtle_helmet 海龟壳 wooden 木 stone 石 iron 铁 golden 金 diamond 钻石 netherite 下界合金 chainmail 锁链 sword 剑 pickaxe 镐 axe 斧 hoe 锄 shovel 锹 helmet 头盔 chestplate 胸甲 leggings 护腿 boots 靴子'
].join(' '));
const missing=new Set();
function label(id) {
  if(id.startsWith('#')) return names[short(id.slice(1))]+' '+code(id);
  const k=short(id);
  const t=id.startsWith('minecraft:') ? names[k] : tr['item.'+ns+'.'+k] || tr['block.'+ns+'.'+k] || tr['enchantment.'+ns+'.'+k] || names[k];
  if(t) return t;
  missing.add(id); return code(id);
}
const mod=k=>ns+':'+k, mc=k=>'minecraft:'+k;
const comp = c=>Object.entries(c||{}).map(([k,v])=>{
  switch(short(k)) {
    case 'stored_enchantments': return Object.entries(v.levels).map(([id,n])=>label(id)+' '+n).join('、');
    case 'max_damage': return '耐久上限 '+v;
    case 'potion_contents': return label(v.potion||v);
    case 'instrument': return short(v).replace('_goat_horn','');
    case 'item_name': {const name=typeof v==='string'?JSON.parse(v):v;return tr[name.translate]||name.text||name.translate;}
    case 'custom_data': return code(JSON.stringify(v));
    default: throw Error('未处理物品组件 '+k);
  }
}).join('，');
function itemName(id,c,strict) {
  const extra=comp(c);
  return label(id)+(extra?'（'+extra+'）':'')+(strict?'＊':'');
}
function options(i) {
  if(Array.isArray(i)) return i.flatMap(options);
  if(i.type==='neoforge:compound') return i.children.flatMap(options);
  const list=i.tag?'#'+i.tag:i.item??i.items??(typeof i==='string'?i:null);
  if(!list || (i.type && i.type!=='neoforge:components')) throw Error('未处理原料 '+JSON.stringify(i));
  return [list].flat().map(id=>({id,text:itemName(id,i.components,i.strict)}));
}
const all = new Map(), outputs = new Map(), inputs = new Map(), loot = new Map(), disabled=[];
const append=(map,k,v)=>{if(!map.has(k)) map.set(k,[]);map.get(k).push(v);};
const methods = {crafting_shaped:'有序', crafting_shapeless:'无序', smelting:'熔炉', blasting:'高炉', smoking:'烟熏炉', campfire_cooking:'营火', smithing_transform:'锻造',immortal_compass:'特殊无序'};
const compass=java('curse/compass/CompassRecipe'), wither=java('expedition/WitherSpoils');
const origins=new Map([...required(compass,/SOURCES\s*=\s*Map\.of\(([^;]+)\);/).matchAll(/"(\w+)"\s*,\s*"(\w+)"/g)].map(([,k,v])=>[mod(k),v]));
const spoils=Object.fromEntries([...wither.matchAll(/(\w+)\s*=\s*material\("(\w+)"\)/g)].map(m=>m.slice(1)));
for(const [,boss,field] of wither.matchAll(/\w+\("(wither\w*)",\s*(\w+),/g)) origins.set(mod(spoils[field]),boss);
const nOrigins=Number(required(compass,/origins\.size\(\)\s*==\s*(\d+)/));
function parse(id,j) {
  if(j['neoforge:conditions']?.some(c=>c.type==='neoforge:false')) {disabled.push(id);return;}
  if(j['neoforge:conditions']?.length || all.has(id)) throw Error('需核对条件或重复配方 '+id);
  const type=short(j.type);
  if(!methods[type]) throw Error('未处理配方 '+id);
  let cells, shape='';
  if(j.pattern){
    const lookup={}; let next=0;
    for(const c of j.pattern.join('')) if(c!==' ' && !lookup[c]) lookup[c]=String.fromCharCode(65+next++);
    cells=Object.entries(lookup).flatMap(([c,key])=>Array(j.pattern.join('').split(c).length-1).fill([j.key[c],key]));
    shape=code(j.pattern.map(row=>[...row].map(c=>lookup[c]||'·').join('')).join('/'));
  }else if(type==='immortal_compass'){
    cells=Array(nOrigins).fill([[...origins.keys()],'']);
    j.result={id:mod('immortal_compass')};
  }else cells=(j.ingredients|| (j.template?[j.template,j.base,j.addition]:[j.ingredient])).map(i=>[i,'']);
  const slots=cells.map(([ingredient,key])=>({key,items:options(ingredient)}));
  const out=typeof j.result==='string'?j.result:j.result.id;
  const row={id,type,slots,shape,out,product:itemName(out,j.result.components),count:j.result.count??1,time:j.cookingtime};
  all.set(id,row); append(outputs,out,row);
  for(const s of slots) for(const mat of uniq(s.items.map(o=>o.id))) append(inputs,mat,{row,choice:s.items.some(i=>i.id!==mat)});
}
const tables=new Map();
for(const f of files(res)) {
  const m=f.match(/(?:^|\/)data\/([^/]+)\/(recipe|loot_table)\/(.+)\.json$/);
  if(!m) continue;
  const [,space,kind,k]=m, id=space+':'+k, obj=json(res+f);
  if(kind==='recipe') parse(id,obj);
  else tables.set(id,obj);
}
function walk(node,root,seen=new Set()){
  if(!node||typeof node!=='object') return;
  if(node.type==='minecraft:item') append(loot,node.name,root);
  if(node.type==='minecraft:loot_table' && tables.has(node.value) && !seen.has(node.value)){
    seen.add(node.value); walk(tables.get(node.value),root,seen);
  }
  Object.values(node).forEach(v=>walk(v,root,seen));
}
for(const [id,t] of tables) walk(t,id);

// Keep vanilla item IDs distinct from mod IDs (notably both namespaces have echo_shard).
const eq=java('equipment/Equipment'), fit=java('equipment/Fittings'), tpl=java('equipment/EquipmentTemplate');
const gear=java('equipment/GearPolicy'), gripJava=java('equipment/WeaponGrip'), honing=java('equipment/Honing');
const weapons=[...eq.matchAll(/new Material\("(\w+)"/g)].map(m=>m[1]);
const common=weapons.filter(m=>m!=='sepulchral');
const armor=[...fit.matchAll(/^\s*armor\("(\w+)"/gm)].map(m=>m[1]).concat(strings(required(fit,/for \(String material : List\.of\(([^)]*)\)\)\s*armor/)));
const tools=strings(required(fit,/if \(List\.of\(([^)]+)\)\.contains\(m\.name\(\)\)\)/)).map(s=>s==='gold'?'golden':s);
const bows=strings(required(fit,/BOW_MATERIALS\s*=\s*List\.of\(([^)]+)\)/));
const linings=[...java('traits/Linings').matchAll(/register\("(\w+_lining)"/g)].map(m=>mod(m[1]));
const supplies=new Map([...honing.matchAll(/case "(\w+)" -> (Items|Materials)\.(\w+)/g)].map(([,mat,ref,field])=>[mat,(ref==='Items'?mc:mod)(field.toLowerCase())]));
const crowns=split('royal regal sepulchral');
for(const m of crowns) supplies.set(m,mod(m+'_ingot'));
function refs(source) {
  return [...source.matchAll(/\b(Items|Materials|Bosses|PrimitiveCraft)\.([A-Z_]+)/g)].map(([,owner,field])=>{
    const id=owner==='Bosses'?{FROST:'frost_plate',EMBER:'ember_scale',WIND:'wind_membrane'}[field]:field.toLowerCase();
    if(!id) throw Error('未知装配选项 '+field);
    return owner==='Items'?mc(id):mod(id);
  });
}
const ties=refs(required(tpl,/var ties =([\s\S]*?)yield List\.copyOf\(ties\)/));
const storage=required(tpl,/storageOptions\(int column\)([\s\S]*?)default ->/);
const packMats=refs(required(storage,/case 0 -> ([^;]+)/));
const packFrame=refs(required(storage,/BACKPACK \? ([^:]+)/));
const buckles=refs(required(storage,/: List\.of\(([^;]+);/));
const straps=refs(required(storage,/case 2 -> ([^;]+)/));
const grips={grip:refs(required(gripJava,/List<ItemStack> options\([\s\S]*?new ArrayList<ItemStack>\(\);([\s\S]*?)for \(var item/)),long_shaft:[],short_grip:[]};
const baseGrips=strings(required(gripJava,/String material : List.of\(([^)]+)\)/));
for(const shape of Object.keys(grips)){
  for(const mat of baseGrips) {
    if(shape==='grip' && ['stick','bone'].includes(mat)) continue;
    grips[shape].push(mod((mat==='stick'?'':mat+'_')+shape));
  }
}
for(const [,id,shape] of gripJava.matchAll(/items\.register\("(\w+)", \(\) -> new WeaponGrip\("(\w+)"/g)) grips[shape].push(mod(id));
const groups={};
for(const [k,suffix] of Object.entries({blade:'sword_blade',point:'spear_head',edge:'dagger_blade',axe:'axe_head',pick:'pickaxe_head',guard:'sword_guard'}))
  groups[k]=(k==='blade'?weapons:common).map(m=>mod(m+'_'+suffix));
for(const role of split('helmet chestplate leggings boots')) groups[role]=armor.concat(role==='helmet'?['turtle']:[]).map(m=>mod('core_'+m+'_'+role));
for(const role of split('hoe shovel')) groups[role]=tools.map(m=>mod('core_'+m+'_'+role));
for(const role of ['bow','crossbow']) groups[role]=['',...bows.map(m=>m+'_')].map(prefix=>mod('core_'+prefix+role));
groups.shield=common.map(m=>mod('core_'+(m==='iron'?'':m+'_')+'shield'));
for(const [,k] of fit.matchAll(/^\s*add\("(\w+)"/gm)) if(!groups[k] && k!=='turtle_helmet') groups[k]=[mod('core_'+k)];
Object.assign(groups,{grip:grips.grip,shaft:grips.long_shaft,short_grip:grips.short_grip,tie:ties,lining:ties.concat(linings),pack_material:packMats,pack_frame:packFrame,buckle:buckles,pack_tie:straps});
const within=new Map(), blueprints=[];
const roleName=k=>tr['assembly.'+ns+'.role.'+k];
const templateName=k=>tr['assembly.'+ns+'.template.'+k];
for(const [,constant,params] of tpl.matchAll(/^\s{4}([A-Z_]+)\(("[^\n]+)\)[,;]/gm)){
  const id=constant.toLowerCase(),base=id.replace(/^heavy_/,'').replace(/^(round|tower)_shield$/,'shield');
  const bag=['backpack','belt'].includes(id);
  const weights=workshop.weights[base];
  const columns=strings(params).map(r=>{
    const key=bag && (r==='frame'||r==='tie')?'pack_'+r:({primary:'axe',secondary:'axe',string:'tie',frame:'grip'})[r]||r;
    if(!groups[key]?.length||!roleName(r)||!bag&&!Number.isFinite(weights?.[r])) throw Error('装配结构变动 '+id+'/'+r);
    for(const item of groups[key]) append(within,item,key);
    return [r,key,bag?null:weights[r]];
  });
  blueprints.push({id,columns});
}
const vanilla=required(gear,/Set<String> disabledPaths\(\)\s*\{([\s\S]*?)return Set\.copyOf/);
const oldGear=strings(required(vanilla,/new HashSet<>\(List\.of\(([^)]+)\)/));
for(const [,bases,kinds] of vanilla.matchAll(/String base : List\.of\(([^)]+)\)\)\s*for \(String kind : List\.of\(([^)]+)\)/g)){
  for(const b of strings(bases)) for(const k of strings(kinds)) {
    oldGear.push(b+'_'+k); names[b+'_'+k]=names[b]+names[k];
  }
}
const salvaged=new Map();
for(const id of oldGear) {
  const [,mat,k]=id.match(/^(\w+)_(axe|sword|pickaxe)$/)||[];
  const out=mod(!k?'core_'+id:(mat==='golden'?'gold':mat)+'_'+k+(k==='sword'?'_blade':'_head'));
  if(!within.has(out)) throw Error('替换物不在装配模板 '+out);
  salvaged.set(out,mc(id));
}
const forge=new Map(), issues=new Set();
const warn=s=>issues.add(s);
const steels=split('frost_iron ember_steel violet_steel dark_steel'), golds=split('white_gold red_gold violet_gold dark_gold');
const specific=split('frost_marrow flame_gland storm_sac umbral_marrow').map(mod), auxiliaries=[mc('snowball'),mod('ember_core'),mc('amethyst_shard'),mc('blackstone')];
const metals=['bronze','steel',...steels,...golds];
const guarded=[...steels,...golds,...crowns];
const tag=k=>'#c:ingots/'+k;
forge.set('bronze',[[tag('copper'),tag('copper'),tag('copper'),tag('tin')],4]);
forge.set('steel',[[...Array(4).fill(tag('iron')),mc('charcoal'),mc('charcoal'),mod('rock_shell')],4]);
steels.forEach((m,i)=>{
  forge.set(m,[[...Array(4).fill(mod('steel_ingot')),mod('frost_flux'),specific[i],auxiliaries[i]],4]);
  forge.set(golds[i],[[mod(m+'_ingot'),mod(m+'_ingot'),mc('gold_ingot'),mc('gold_ingot'),mod('aether_crystal'),mod('chime_gem')],2]);
});
const rows=k=>outputs.get(k)||[];
const mandatory=(r,mat)=>r.slots.some(s=>s.items.every(i=>i.id===mat));
const same=(r,expected,n=1)=>r.count===n && r.slots.map(s=>uniq(s.items.map(i=>i.id)).sort().join('|')).sort().join('+')===[...expected].sort().join('+');
const cook=['smelting','blasting'];
function checkFurnace(out,allowed){
  for(const ingredient of allowed) for(const method of cook) if(!rows(out).some(r=>r.type===method&&same(r,[ingredient]))) warn('缺少'+methods[method]+'路线 '+label(ingredient)+' → '+label(out));
  for(const r of rows(out)) if(!cook.includes(r.type)||!allowed.some(i=>same(r,[i]))) warn('熔炼绕过原料或产量异常 '+r.id);
}
for(const [m,[expected,n]] of forge){
  const blend=mod(m+'_blend');
  if(!rows(blend).length) warn('缺失 '+label(blend));
  for(const r of rows(blend)) if(!same(r,expected,n)) warn('混合料投入或产量不符 '+r.id);
  checkFurnace(mod(m+'_ingot'),[blend]);
}
checkFurnace(mod('frost_flux'),split('raw_frost_iron frost_iron_ore deepslate_frost_iron_ore').map(mod));
checkFurnace(mod('tin_ingot'),split('raw_tin tin_ore deepslate_tin_ore').map(mod));
for(const id of ['advanced_bandage','emergency_bandage'].map(mod)) {
  if(!rows(id).length||rows(id).some(r=>mandatory(r,mod('yarrow')))) warn('缺配方或需强制使用蓍草 '+label(id));
}
const rareRaw=[...specific,...crowns.map(m=>mod(m+'_ingot')),...split('rock_shell raw_frost_iron frost_iron_ore deepslate_frost_iron_ore aether_crystal chime_gem ancient_fragment void_crystal inferno_gem pyre_gem skyheart_gem rime_gem').map(mod),mc('diamond'),mc('netherite_ingot')];
const stockCost={grip:1,long_shaft:2,short_grip:1,boots:4,chestplate:8,helmet:5,leggings:7,bow:2,crossbow:2,shield:1,axe_head:3,dagger_blade:1,pickaxe_head:3,spear_head:2,sword_blade:2,sword_guard:1,hoe:2,shovel:1};
const minimum=(m,part)=>{
  if(m==='netherite' && ['boots','chestplate','helmet','leggings','hoe','shovel'].includes(part)) return 1;
  if(crowns.includes(m)&&part==='axe_head') return 5;
  return stockCost[part];
};
const blocked=new Set(oldGear.map(mc));
const advancedMaterial=id=>id.startsWith(ns+':')&&guarded.find(m=>short(id).replace(/^core_/,'').startsWith(m+'_')&&!/(_ore)$/.test(id));
for(const r of all.values()){
  if(rareRaw.includes(r.out)) warn('稀有原料可直接合成 '+r.id);
  if(salvaged.has(r.out) && r.id.startsWith('minecraft:') && r.count!==1) warn('原版替代产量异常 '+r.id);
  if(blocked.has(r.out)) warn('禁用装备仍可合成 '+r.id);
  if(/^(modular_|fitted_)/.test(short(r.out))) warn('整件装备绕过装配 '+r.id);
  const k=short(r.out).replace(/^core_/,'');
  const m=[...metals,...crowns,'netherite','diamond'].find(m=>k.startsWith(m+'_'));
  if(!m||/_(?:blend|ingot|ore)$/.test(k)||!r.out.startsWith(ns+':')) continue;
  const stock=supplies.get(m);
  const requiredCount=minimum(m,k.slice(m.length+1));
  const actual=r.slots.filter(s=>s.items.every(i=>i.id===stock)).length;
  if(!mandatory(r,r.out)&&actual<(requiredCount||1)) warn('零件主材用量不足 '+r.id);
  if(r.count!==1) warn('零件复制或额外产出 '+r.id);
  if(/^netherite_(boots|chestplate|leggings|helmet|hoe|shovel)$/.test(k)&&(!mandatory(r,mc('netherite_upgrade_smithing_template'))||!mandatory(r,mod('core_'+k.replace('netherite','diamond'))))) warn('下界合金升级缺少模板或钻石件 '+r.id);
}
for(const [out,t] of loot) if(advancedMaterial(out)||specific.includes(out)) warn('战利品直出 '+label(out)+' · '+uniq(t).map(short).join('、'));
const salvage=required(gear,/static ItemStack salvage\([^{]+\{([\s\S]*?)\n    \}/);
const restricted=strings(salvage.match(/case ("[\s\S]+?) -> Materials\.STEEL_INGOT\.toStack\(\)/)?.[1]||'');
for(const m of guarded) if(!restricted.includes(m)) warn('制式装备回收未隔离 '+m);
for(const s of [...within.keys()]) if(!rows(s).length && !salvaged.has(s) && advancedMaterial(s)) warn('缺少高阶零件来源 '+s);

// Non-JSON paths. Fail explicitly on a changed schema; a missing pattern must not imply a clean audit.
const menu=java('materials/AssemblyMenu'), partBench=java('materials/PartBench'), coreBench=java('materials/AssemblyCore');
const service=java('materials/AssemblyService'), accessories=java('accessories/Accessories');
const maxHone=+required(java('equipment/HoningProgress'),/MAX_REINFORCEMENT\s*=\s*(\d+)/);
const maintenance=java('equipment/AnvilRepairs'), universal=refs(required(maintenance,/private static boolean matches\([^{]+\{([\s\S]*?)\n    \}/));
const supportNames=strings(required(partBench,/PATTERNS\s*=\s*List\.of\(([^)]+)\)/));
const [beltStart,packStart]=required(accessories,/mainMaterial,(belt\?\d+:\d+)/).slice(5).split(':').map(Number);
const [packMax,beltMax]=required(accessories,/gear\.slot==0\?(\d+:\d+)/).split(':').map(Number);
for(const [source,needle] of [[menu,'recovered = List.of(GearPolicy.recoveredCore(stack))'],[menu,'displayParts(Equipment.parts(stack))'],[gear,'Math.ceilDiv((long) input.getDamageValue()'],[partBench,'recipe.matches(input,world)'],[coreBench,'recipe.getIngredients()'],[service,'Accessories.upgrade(work,payment)'],[java('equipment/FieldRepair'),'int limit = max / 5'],[java('equipment/HoningProgress'),'reinforcement + 1']]) {
  if(!source.includes(needle)) warn('动态消耗规则待复核 '+needle);
}
const primitive=java('primitive/PrimitiveCraft');
const steps={
  KNAP_AXE:['stone_blank','石面顶侧'],KNAP_PICK:['stone_blank','石面非顶侧'],GRIND_AXE:['rough_axe_edge','石面研磨'],GRIND_PICK:['rough_pick_edge','石面研磨'],
  DRY:['clay_flask','点燃的营火'],FIRE:['dry_flask','坑窑内点燃的营火']
};
const field=[...required(primitive,/enum Step \{([\s\S]*?);/).matchAll(/(\w+)\((\d+),\s*(\d+),\s*"(\w+)"\)/g)].map(([,step,n,t,k])=>{
  const [item,where]=steps[step];
  if(advancedMaterial(mod(k))) warn('野外加工直出 '+k);
  return {step,where,input:mod(item),n,t:t/20,out:mod(k)};
});
if(field.length!==Object.keys(steps).length) warn('野外加工步骤待更新');
const market=java('golden/trade/PiglinMarket');
dictionary('netherite_scrap 下界合金碎片 snow_block 雪块');
const chiefs=[...java('golden/tribe/Tribe').matchAll(/^\s*([A-Z]+)\(Biomes\.[^\n]*,"(\w+)","(\w+)",\d+\)[,;]/gm)].map(([,name,tool,metal])=>{
  const id=name.toLowerCase();
  const tip=mod(metal+'_'+tool+(['sword','dagger'].includes(tool)?'_blade':'_head'));
  const handle={spear:mod('long_shaft'),dagger:mod('short_grip')}[tool]||mc('stick');
  const parts=[tip,handle,mc('string')];
  if(tool==='sword') parts.push(mod(metal+'_sword_guard'));
  return {id,tool,metal,parts};
});
if(chiefs.length!==5 || !java('golden/tribe/PiglinTribes').includes('spawnAtLocation(tribe.weapon(true))')) warn('酋长战利品待复核');
const tribes=chiefs.map(c=>tr['entity.'+ns+'.'+c.id+'_chief'].replace('酋长','')), merchant=[];
const stage=n=>tr['ui.'+ns+'.pressure.stage.'+n].split(' ')[0]+'阶';
for(const [,pool,branches,price,limit] of market.matchAll(/var (\w+)\s*=\s*switch\s*\(tribe\)\s*\{([\s\S]*?)\};\s*add\("\w+",(\d+),\1,(\d+),/g)) {
  const offers=[];
  for(const [,key,expr] of branches.matchAll(/(case \d+|default)\s*->\s*([^;]+);/g)) {
    const [m,ref,k,qty]=expr.match(/(Items|ExpeditionOres|Materials)\.([A-Z_]+)(?:\.toStack\(|,\s*)?(\d+)?/)||[];
    if(!m) {warn('猪灵商人待核 '+expr);continue;}
    const id=(ref==='Items'?mc:mod)(k.toLowerCase());
    if(advancedMaterial(id)||specific.includes(id)) warn('猪灵交易直出 '+label(id));
    offers[key==='default'?0:+key.slice(5)]=[id,Number(qty||1)];
  }
  merchant.push({pool,price,limit,offers});
}
if(merchant.length!==2 || merchant.some(r=>r.offers.filter(Boolean).length!==5)) warn('重查猪灵高阶货单');
const issued=java('materials/DrakeCatalysts');
const range=(base,span)=>Number(base)+'～'+(Number(base)+Number(span)-1);
const scales=[...issued.matchAll(/(\d+)\s*\+\s*drake\.getRandom\(\)\.nextInt\((\d+)\)/g)].map(([,a,b])=>range(a,b));
const wild=range(...issued.match(/(\d+)\s*\+\s*guardian\.getRandom\(\)\.nextInt\((\d+)\)/).slice(1));
const [den,plain,spread]=issued.match(/denWatcher\(\)\s*\?\s*(\d+)\s*:\s*(\d+)\)\s*\+\s*drake\.getRandom\(\)\.nextInt\((\d+)\)/).slice(1);
const catalystDrops={
  frost_marrow:'霜冠龙 '+scales[1]+'，永冻古龙 '+scales[0],
  flame_gland:'赤嶂龙 '+range(plain,spread)+'（守巢 '+range(den,spread)+'），焚世古龙 '+scales[0]+'，熔岩龙 '+wild,
  storm_sac:'雷翼龙 '+scales[1]+'，风暴古龙 '+scales[0],
  umbral_marrow:'野生骨龙、熔岩巨兽各 '+wild
};
for(const id of specific) if(!issued.includes('Materials.'+short(id).toUpperCase())) warn('龙材掉落待复核 '+label(id));
const filesJava=files(src).filter(f=>f.endsWith('.java')&&!/Test|clienthud|guide\//.test(f));
const literal=new RegExp('(?:Materials\\.(?:'+guarded.join('|')+')_INGOT|"(?:'+guarded.join('|')+')_ingot")','i');
for(const file of filesJava){
  const javaText=read(src+file);
  if(!/^(?:equipment\/(?:Honing|KitArmor)|materials\/Materials|golden\/gear\/RoyalGear|illager\/rewards\/IllagerRewards|curse\/king\/KingRelics)\.java$/.test(file)) {
    for(const line of javaText.split('\n')) if(literal.test(line)&&/ItemStack|toStack|spawnAtLocation|drop\(|add\(|setItem\(/.test(line)) warn('代码可能直发高级锭 '+file+' '+line.trim());
  }
  for(const [,m] of javaText.matchAll(/(?:setItem\(|spawnAtLocation\(|drop\()[^\n;]*?(?:Equipment\.(?:head|guard)\(|Fittings\.core\()[^\n;]*?"(\w+)"/g))
    if(guarded.some(g=>m===g||m.startsWith(g+'_'))) warn('代码可能直发高级部件 '+file+' '+m);
}
for(const [k,v] of Object.entries({brand_long_shaft:'ember_steel',rime_long_shaft:'steel',censer_short_grip:'steel'}))
  if(!rows(mod(k)).length||rows(mod(k)).some(r=>!mandatory(r,mod(v+'_ingot')))) warn('特殊柄杆缺少对应锭 '+k);
const oreData=[java('expedition/ExpeditionOres'),java('expedition/deposits/ExpeditionDeposits')].flatMap(s=>
  [...s.matchAll(/^\s*(\w+)\(Level\.(\w+),\s*(\d+),\s*(-?\d+),\s*(-?\d+),/gm)].map(([,key,dim,stage,min,max])=>({key:key==='ANCIENT'?'ancient_vein':key.toLowerCase()+'_ore',dim:{OVERWORLD:'主世界',NETHER:'下界',END:'末地'}[dim],stage,min,max})));
if(oreData.length!==7) warn('矿脉阶段表待更新');
for(const key of ['frost_iron_ore','tin_ore']) {
  const data=json(res+'data/'+ns+'/worldgen/placed_feature/'+key+'.json');
  const height=data.placement.find(p=>p.type==='minecraft:height_range').height;
  oreData.unshift({key,dim:key==='tin_ore'?'主世界':'主世界寒带山地',stage:0,min:height.min_inclusive.absolute,max:height.max_inclusive.absolute});
}
const entity=k=>tr['entity.'+ns+'.'+k]||tr['boss.'+ns+'.'+k];
const byMob={
  blood_fang:'vampire_lord',hollow_plate:'hollow_knight',lunar_heart:'moon_wolf',marshal_sigil:'bone_marshal',frost_plate:'snow',wind_membrane:'sky',ember_scale:'fire',
  ring_basalt:'stone_gaoler',censer_heart:'furnace_priest',folded_star:'star_weaver',tide_pearl:'tide_regent',brand_core:'forge_colossus',veil_fin:'veil_ray',
  infernal_heart:'wither_nether',void_lens:'wither_end',wither_marrow:'wither',astral_chitin:'astral_devourer',void_scale:'void_dragon',void_fang:'ancient_void_dragon',parallax_shard:'end_monarch',
  den_crest:'rock_den_chief',soul_prism:'soul_fragment',triune_scale:'elemental_dragon_king',cataclysm_heart:'cataclysm_drake',permafrost_heart:'permafrost_drake',tempest_heart:'tempest_drake',
  phoenix_heart:'phoenix',phoenix_plume:'phoenix',xuanwu_scute:'xuanwu',xuanwu_pearl:'xuanwu',tiger_whisker:'white_tiger',tiger_fang:'white_tiger',jiao_scale:'jiaolong',jiao_pearl:'jiaolong',zhu_scale:'zhulong',zhu_heart:'zhulong',
  hydra_fang:'hydra',ember_mane:'chimera',styx_chain:'cerberus',cyclops_lens:'cyclops',ink_pearl:'kraken',abyssal_scute:'leviathan',gorgon_opal:'medusa',maze_horn:'minotaur',
  cockatrice_iris:'cockatrice',unicorn_pearl:'unicorn',wyvern_pinion:'wyvern'
};
const direct={
  ...catalystDrops,warden_resonance:'监守者',dragon_oath_scale:'末影龙（3～5）',prism_lens:'远古守卫者',evoker_sigil:'唤魔者',ravager_horn:'劫掠兽',
  life_essence:'Ⅳ阶起的有效首领结算或迷宫随机奖励',ancient_heart_fragment:'Ⅵ阶有效首领结算或迷宫随机奖励',
  raw_water:'空陶罐装水',echo_shard:'Ⅱ阶起参与有效狩猎，按猎物类别冷却',spire_seal:'烽楼顶层守卫',bark_strip:'原木去皮',
  frost_flux:'烽楼登顶首胜（1～3）、要塞军械库',steel_ingot:'烽楼工坊或制式装备回收',steel_sword_guard:'烽楼工坊',
  aether_crystal:'末地外岛晶洞',rime_gem:'烽楼复战',pyre_gem:'烽楼复战',chime_gem:'烽楼复战',
  plant_fiber:'空手采草、蕨类、枯萎灌木或树叶',stone_blank:'空手挖砂砾、砂土，部分泥沙也有概率出产',ember_core:'烈焰人（25%）',
  clean_water:'空陶罐接雨或营火融雪',field_patch:'研磨粗刃时副手用植物纤维',core_trident:'溺尸三叉戟替换'
};
for(const [k,v] of Object.entries(byMob)) {
  if(!entity(v)) throw Error('缺失掉落主体 '+v);
  direct[k]=entity(v);
}
for(const [m,owner,ownerClass] of [['royal','golden_sovereign','golden/gear/RoyalGear'],['regal','war_king','illager/rewards/IllagerRewards'],['sepulchral','undead_king','curse/king/KingRelics']]) {
  const roll=java(ownerClass).match(/new ItemStack\(INGOT\.get\(\),\s*(\d+)\s*\+\s*\w+\.getRandom\(\)\.nextInt\((\d+)\)/);
  direct[m+'_ingot']=entity(owner)+'（'+range(...roll.slice(1))+'）';
}
for(const f of field) direct[short(f.out)]=f.where+'加工';
for(const chief of chiefs) for(const part of chief.parts) if(part.startsWith(ns+':')) {
  const k=short(part);
  direct[k]=[direct[k],'拆解'+entity(chief.id+'_chief')+'战利品'].filter(Boolean).join('、');
}
for(const r of merchant) for(const [i,offer] of r.offers.entries()) if(offer && offer[0].startsWith(ns+':')) {
  const k=short(offer[0]); direct[k]=[direct[k],tribes[i]+'商人'].filter(Boolean).join('、');
}
for(const id of inputs.keys()){
  const k=short(id);
  if(k.endsWith('_remnant')) direct[k]=entity(k.replace('_remnant',''));
  else if(k.endsWith('_crest')&&!direct[k]) direct[k]=entity(k.replace('_crest','_chief'));
  else if(k.match(/^illager_.+_mark$/)) direct[k]=entity(k.replace('_mark',''));
}

const out=[];
const line=(...v)=>out.push(...v,'');
const cell=s=>String(s).replaceAll('|','&#124;').replaceAll('\n',' ');
function table(headers,body) {
  const row=arr=>'| '+arr.map(cell).join(' | ')+' |';
  out.push(row(headers),row(headers.map(()=>'---')));
  for(const arr of body) {
    if(arr.length!==headers.length||arr.some(x=>x==null)) throw Error('表格数据不完整 '+JSON.stringify(arr));
    out.push(row(arr));
  }
  out.push('');
}
function combine(r) {
  if(r.type==='immortal_compass') return '不同来源的战利品任选 '+nOrigins+' 种，各 1 份（见下方来源表）';
  const counts=new Map();
  for(const s of r.slots) {
    let names=uniq(s.items.map(i=>i.text));
    if(names.length===8 && s.items.every(i=>i.id===mc('goat_horn'))) names=['山羊角（八种原版音色任选）'];
    const k=(s.key?s.key+'＝':'')+(names.length>1?'〔'+names.join('／')+'〕':names[0]);
    counts.set(k,(counts.get(k)||0)+1);
  }
  return [...counts].map(([k,n])=>k+'×'+n).join(' ＋ ');
}
function category(id) {
  const k=short(id);
  if(id.startsWith('#')) return '通用标签';
  if(k.endsWith('_blend')) return '混合料';
  if(k.endsWith('_ingot')||/_nugget$|^gold_block$|^netherite_scrap$/.test(k)) return '金属';
  if(specific.includes(id)) return '专属龙材';
  if(k==='frost_flux'||k==='rock_shell'||auxiliaries.includes(id)||k==='charcoal') return '冶炼辅料';
  if(/(_ore|_vein)$|^raw_(tin|frost_iron)$/.test(k)) return '矿石与粗矿';
  if(/_gem$|_crystal$|^diamond$|^amethyst_shard$|^ancient_fragment$|^lapis_lazuli$|^emerald$|^quartz$|^redstone$/.test(k)) return '宝石与晶体';
  if(k.startsWith('core_')||/_(blade|head|guard)$/.test(k)) return '主件与剑格';
  if(packMats.includes(id)||within.has(id)) return '柄杆、衬里与装配辅料';
  if(k.endsWith('bandage')||/^(yarrow|pain_patch|field_patch|splint|herbal_dressing)$/.test(k)) return '医疗与修补';
  if(k.endsWith('pendant')||/_(ring|charm|amulet)$/.test(k)) return '饰品';
  if(k.endsWith('_remnant')||k.endsWith('_mark')||k.endsWith('_crest')||byMob[k]||origins.has(id)) return '狩猎与遗物';
  if(id.startsWith('minecraft:')) return '原版物资';
  if(/(food|harvest|survival)\//.test(rows(id)[0]?.id)||/_meat$|^(tomato|onion|leek|maize|oat|pea|cabbage|radish|beetle_grub|stinger_tail|snare_bud|wild_fowl|ray_fillet|raw_water)$/.test(k)) return '饮食与生存';
  return '其他材料与成品';
}
const categories=['金属','混合料','冶炼辅料','专属龙材','矿石与粗矿','宝石与晶体','柄杆、衬里与装配辅料','主件与剑格','医疗与修补','饮食与生存','狩猎与遗物','饰品','通用标签','原版物资','其他材料与成品'];
const compare=(a,b)=>categories.indexOf(category(a))-categories.indexOf(category(b))||(a<b?-1:a>b?1:0);
const catalog=[...all.values()].sort((a,b)=>compare(a.out,b.out)||(a.id<b.id?-1:1));
catalog.forEach((r,i)=>r.no='R'+String(i+1).padStart(3,'0'));
const stocks=uniq([...inputs.keys(),...within.keys(),...supplies.values(),...field.map(f=>f.input),...universal,mc('snow_block'),mod('field_patch'),mod('flask')]).sort(compare);
const action=(id)=>uniq(within.get(id)||[]).map(k=>'装配·'+groupName(k));
const groupName=k=>({pack_frame:'背包连接件',pack_tie:'收纳绑带',tie:'绑带／弦线',grip:'握把／连接件',axe:'斧刃'}[k]||roleName(k));
const numbers=a=>uniq(a.map(r=>r.no)).sort().join('、');
const nearby={foundry_slag:'熔炉矿渣箱',ruined_foundry:'熔炉遗迹',snow_tomb:'雪墓',sky_crossing:'断空遗迹',sunken_city:'沉城',dungeon_supplies:'迷宫补给',tomb_ossuary:'墓穴藏骨室',hollow_gallery:'空廊',crystal_hollow:'晶洞',wayfarer_stop_bark:'树皮补给点',wayfarer_stop_dig:'挖掘补给点',wayfarer_stop_camp:'营地补给点'};
function lootName(id) {
  const [group,...parts]=short(id).split('/'),key=parts.join('/');
  if(group==='entities') return entity(key)||code(key);
  if(group==='blocks') return tr['block.'+ns+'.'+key]||code(key);
  if(parts[0]==='waypoints') return tr['waypoint.'+ns+'.'+parts[1]]||code(key);
  if(parts[0]==='frontier') return '边境遗迹·'+({supplies:'入口补给',cache:'侧室',stock:'进阶侧室',span:'灾厄断桥哨塞',belfry:'诅咒钟楼',loom:'蛛母织场',tide:'沉没祭庭',signal:'远征军烽燧',labyrinth:'失落石阵迷宫'}[parts[1]]||code(key));
  if(parts[0]==='golden_court') return '黄金王庭·'+(tr['court.'+ns+'.'+parts[1]]||code(key));
  if(key.startsWith('wayfarer_ruin_')) return '古驿站·'+({cold:'寒带',hot:'炎热',temperate:'温带'})[key.split('_').pop()];
  if(key==='advanced_books') return '高级附魔书宝箱';
  return nearby[key]||nearby[key.replace('_advanced','')]&&nearby[key.replace('_advanced','')]+'（进阶）'||code(key);
}
const vanillaSource={
  copper_ingot:'熔炼粗铜',gold_block:'9 金锭合成',gold_ingot:'熔炼粗金或 9 金粒合成',gold_nugget:'下界金矿或分解金锭',
  iron_ingot:'熔炼粗铁或 9 铁粒合成',iron_nugget:'分解铁锭',netherite_ingot:'4 下界合金碎片和 4 金锭合成',
  amethyst_shard:'紫晶洞内成熟紫水晶簇',blackstone:'下界黑石层、玄武岩三角洲',charcoal:'烧炼原木',snowball:'锹挖积雪',diamond:'钻石矿石、烽楼登顶首胜',
  emerald:'村民交易或绿宝石矿石',lapis_lazuli:'青金石矿石',quartz:'下界石英矿石',redstone:'红石矿石',
  bamboo:'丛林、竹林',bone:'骷髅类掉落',leather:'牛、马等掉落或 4 兔子皮合成',rabbit_hide:'兔子掉落',stick:'2 木板合成，或空手采草木',string:'蜘蛛掉落或破坏蜘蛛网',turtle_scute:'幼年海龟长大时掉落',
  apple:'橡树或深色橡树树叶',baked_potato:'烤马铃薯',blaze_powder:'分解烈焰棒',blaze_rod:'烈焰人掉落',book:'3 纸和 1 皮革合成或拆书架',bowl:'木板合成',bread:'3 小麦合成',
  breeze_rod:'试炼密室旋风人',brown_mushroom:'阴暗处或下界',cactus:'沙漠、恶地',calcite:'紫晶洞外层或裸岩山峰',carrot:'村庄农田或僵尸掉落',chain:'2 铁粒和 1 铁锭合成',
  chorus_fruit:'末地外岛紫颂植株',clay_ball:'水底黏土块',cobbled_deepslate:'挖掘深板岩',cobblestone:'挖掘石头',
  dandelion:'草地采花',dried_kelp:'烘干海带',echo_shard:'远古城市宝箱',egg:'鸡下蛋',elytra:'末地船',ender_pearl:'末影人掉落或猪灵交易',feather:'鸡掉落',
  fire_charge:'煤或木炭、火药与烈焰粉合成',flint:'挖掘砂砾',ghast_tear:'恶魂掉落',glass_bottle:'玻璃合成',glow_berries:'繁茂洞穴的洞穴藤蔓',goat_horn:'山羊冲撞硬质方块',
  golden_carrot:'胡萝卜配 8 金粒',heavy_core:'试炼密室不祥宝库',honey_bottle:'对装满蜂蜜的蜂巢或蜂箱使用玻璃瓶',honeycomb:'用剪刀采满蜜蜂巢或蜂箱',
  kelp:'海洋',magma_cream:'岩浆怪掉落或黏液球配烈焰粉',mossy_cobblestone:'圆石配藤蔓或苔藓块',nether_star:'凋灵掉落',nether_wart:'下界要塞灵魂沙田',
  netherite_upgrade_smithing_template:'堡垒遗迹宝箱',obsidian:'水接触熔岩源后开采',oxeye_daisy:'草地采花',poppy:'草地采花或铁傀儡掉落',prismarine_crystals:'守卫者或海晶灯',prismarine_shard:'守卫者掉落',
  pumpkin:'野外南瓜或种植',purpur_block:'末地城或爆裂紫颂果合成',rabbit_foot:'兔子掉落',slime_ball:'小型史莱姆掉落',snow_block:'4 雪球合成',spider_eye:'蜘蛛或洞穴蜘蛛掉落',
  spire_armor_trim_smithing_template:'末地城宝箱',sugar:'甘蔗合成',sugar_cane:'水边种植',sweet_berries:'针叶林浆果丛',tripwire_hook:'铁锭、木棍和木板合成',
  warped_fungus:'下界诡异森林',wheat:'小麦田',wheat_seeds:'采草或收割小麦'
};
function source(id){
  const k=short(id), details=[];
  if(id.startsWith('#')) return '任选标签内的一种物品，每格各选一次';
  if(rows(id).length) details.push(numbers(rows(id)));
  if(id.startsWith('minecraft:')) details.push(vanillaSource[k]||(k.startsWith('cooked_')?'烹饪对应生肉或生鱼':'原版获取'));
  else if(direct[k]) details.push(direct[k]);
  if(salvaged.has(id)) details.push('回收原版'+label(salvaged.get(id)));
  const tables=uniq(loot.get(id)||[]).map(lootName);
  if(tables.length) details.push('可能掉落或开箱：'+uniq(tables).join('、'));
  if(!details.length) warn('来源待补 '+id);
  return details.join('；')||'待核对';
}
function use(id) {
  const uses=inputs.get(id)||[], other=action(id);
  if([...supplies.values(),mc('leather'),mc('turtle_scute'),mod('rock_shell'),mc('string'),mc('prismarine_shard'),mc('breeze_rod'),mc('bone')].includes(id)) other.push('强化与维修');
  if(universal.includes(id)) other.push('主件通修');
  if(packMats.includes(id)) other.push('收纳扩容');
  if(id===mod('field_patch')) other.push('野外修补');
  if(id===mod('flask')||id===mc('snowball')||id===mc('snow_block')) other.push('营火融雪');
  if(id===mod('plant_fiber')) other.push('研磨副产修补材料');
  for(const f of field) if(f.input===id) other.push(f.where+'加工');
  if(id===mc('gold_ingot')) other.push('猪灵交易');
  const required=uses.filter(u=>!u.choice).length;
  return [required,uses.length-required,[numbers(uses.map(u=>u.row)),...other].filter(Boolean).join('；')];
}
const reverse=stocks.map(id=>[category(id),label(id),source(id),...use(id)]);
line('# 《远古之魂》'+version+' 材料与配方手册');
line('先查[金属与龙材](#金属与龙材)、[野外加工](#野外加工)或[装配与回收](#装配与回收)。想知道背包里的材料能做什么，在[材料索引](#材料索引)查名字，再搜索 R 编号定位[逐条配方](#逐条配方)。');
line('按默认数据统计，共 **'+all.size+' 条启用配方、'+outputs.size+' 种产物 ID、'+inputs.size+' 种配方原料或标签**。另有 '+blueprints.length+' 种装配模板、'+within.size+' 种可选装配物品、'+oldGear.length+' 种原版装备回收和 '+field.length+' 道野外加工。不同附魔书、药水共用物品 ID，熔炉和高炉各算一条。');
table(['加工方式','配方条数','不同产物 ID','所有配方各做一次的投入格数','对应产物件数'],Object.entries(methods).map(([k,name])=>{
  const set=catalog.filter(r=>r.type===k);
  return [name,set.length,uniq(set.map(r=>r.out)).length,set.reduce((a,r)=>a+r.slots.length,0),set.reduce((a,r)=>a+r.count,0)];
}));
line('统计只计配方格里的物品。燃料、经验、容器返还和工具磨损另计。装配、拆解、交易及掉落单列，避免把同一份原料重复算成多条合成配方。');
line('## 金属与龙材');
line('先用铜和锡制青铜，或留好铜脊背甲炼钢。粗寒铁、寒铁矿和深层寒铁矿都能炼成寒铁熔剂。要做白钢，还要准备钢锭、霜髓和雪球。把混合料逐个放进熔炉或高炉，每份对应一锭。');
table(['目标','每批投入','混合料产量','全批烧完','主件等级／符文格'],metals.map(m=>{
  const row=rows(mod(m+'_blend'))[0],rules=workshop.materials[m];
  return [label(mod(m+'_ingot')),row?combine(row):'缺配方',row?.count??0,(row?.count??0)*(rows(mod(m+'_ingot'))[0]?.count??0)+' 锭',rules.level+' 级／'+rules.width+'×'+rules.height];
}));
line('**一批钢的去向**　4 铁锭、2 木炭、1 铜脊背甲可制 4 钢锭。再加 1 寒铁熔剂、1 对应龙材、1 辅料，能炼成 4 锭同色钢。全数继续升级需要 4 金锭、2 '+label(mod('aether_crystal'))+'和 2 空鸣宝石，最后得到 4 锭同色金。');
table(['钢种 → 金种','专属材料 ×1','成年野生目标与每次有效掉落量','辅料 ×1'],steels.map((m,i)=>[label(mod(m+'_ingot'))+' → '+label(mod(golds[i]+'_ingot')),label(specific[i]),direct[short(specific[i])],label(auxiliaries[i])]));
line('击杀幼体不计入这四种龙材的掉落。铜脊背甲可从铜脊岩兽等处取得，熔掉可得铜锭。打烈焰人也有 25% 概率取得赤钢用的'+label(mod('ember_core'))+'。');
table(['首领专属锭','获取与产量','使用限制'],crowns.map(m=>[label(mod(m+'_ingot')),direct[m+'_ingot'],m==='sepulchral'?'主件中只做剑刃':'可做武器主件、剑格、盾面和甲片']));
line('**下界合金**　四种护甲核心、锹头和锄头在工作台用对应钻石件、锻造模板和下界合金锭各 1 份升级。剑刃、斧刃、镐头、矛头、短刃、剑格和盾面的配方直接使用合金锭。');
line('### 矿石与宝石');
table(['矿石','采矿产物','维度','世界阶段起点','生成高度参数 Y'],oreData.map(o=>[label(mod(o.key)),[...loot].filter(([k,v])=>v.includes(mod('blocks/'+o.key))&&k!==mod(o.key)).map(([k])=>label(k)).join('、'),o.dim,stage(o.stage),o.min+'～'+o.max]));
line('锡矿和寒铁矿从开局就能找到，其余表内矿脉按世界阶段苏醒。另可在末地外岛晶洞采掘浮光晶脉取得'+label(mod('aether_crystal'))+'。烽楼顶层首胜给 1～3 份寒铁熔剂和等量钻石，复战可得霜纹、烬心或空鸣宝石。');
line('### 猪灵部落高阶货单');
table(['部族',...merchant.map((r,i)=>'交易等级 '+(3+i)+'、世界'+stage(2+i)+'起，金锭×'+r.price+'，限购 '+r.limit+' 次')],tribes.map((t,i)=>[t,...merchant.map(r=>r.offers[i]?label(r.offers[i][0])+'×'+r.offers[i][1]:'待核')]));
line('下界部落酋长的有效猎杀仍可奖励成品武器。武器只能按实际部件拆解，不能拆回锭。普通制式装备回收只抽一件有效部件，若抽中四钢、四金或三种首领锭制成的部件，改给普通钢锭。');
table(['首领','纹章 ×1','成品 ×1','拆解成品所得（各 1 件）'],chiefs.map(c=>[entity(c.id+'_chief'),label(mod(c.id+'_crest')),templateName(c.tool),c.parts.map(label).join('、')]));
line('## 野外加工');
table(['地点与做法','主手投入','时间','产物'],field.map(f=>[f.where,label(f.input)+'×'+f.n,f.t+' 秒',label(f.out)+'×1']));
line('研磨粗刃时可在副手放 1 份植物纤维，完成时额外得到 1 份'+label(mod('field_patch'))+'。坑窑营火的下方和水平四面要用完整石块、泥土类方块、黏土块或红砖块围住，顶部留空。');
line('空陶罐对水源装水得到生水罐，露天接雨得到净水罐。也可以拿空陶罐对点燃的普通营火使用，消耗 4 个雪球或 1 个雪块得到 1 罐净水。');
line('**医疗**　做高级绷带和急救绷带时，一格放蒲公英或虞美人，另一格放糖。两格均可用蓍草替代。其余用料见 '+numbers([...rows(mod('advanced_bandage')),...rows(mod('emergency_bandage'))])+'。');
line('### 不朽罗盘');
line('从下表挑选 '+nOrigins+' 种不同来源的战利品，各放 1 件，无序合成 1 个不朽罗盘。同一来源放满三格也无效。');
table(['来源','可用材料'],[...origins.keys()].map(id=>[direct[short(id)],label(id)]));

line('## 装配与回收');
line('每列消耗 1 件，成功后产出 1 件成品。括号内为该列占装备等级的权重，按各部件等级加权后向上取整。双头斧需要两片斧刃，轻甲和重甲共用主件，三种盾共用盾面。附魔、部件状态与服务器规则也会限制组合。');
table(['模板／产物 ×1','按显示顺序放入','各列可选物品数'],blueprints.map(({id,columns})=>[templateName(id),columns.map(([r,,w])=>roleName(r)+'×1'+(w===null?'':'（'+w+'%）')).join(' ＋ '),columns.map(([,k])=>groups[k].length).join('、')]));
line('### 各列可用材料');
table(['装配列','每格任选一种'],Object.entries(groups).map(([k,g])=>[groupName(k),g.map(label).join('、')]));
line('背包从 '+packStart+' 格扩至 '+packMax+' 格，腰带从 '+beltStart+' 格扩至 '+beltMax+' 格。每次用 1 份最初选择的主材加 1 格，旧存档未记录材质时用皮革。收纳器具另走扩容流程。');
line('### 制件、换件和强化');
line('装配台的制件页按工作台配方逐格核对。'+supportNames.map(s=>label(mod('steel'+s))).join('、')+'等零件可按材料选样，剑格还要匹配扣件。护甲等核心和耐用配件按已启用配方从背包逐份扣料。换件用新件换回原件，强化只改变选中的部件。');
line('单件强化上限 '+maxHone+' 级，从第 1 级起每次消耗与目标等级相同数量的保养材料，升满共 '+maxHone*(maxHone+1)/2+' 份。铁砧修复按损伤和修理效率扣料，每次只修选中部件。');
table(['主件示例','材料等级','符文格','普通保养材料'],weapons.map(m=>[label(mod(m+'_sword_blade')),workshop.materials[m].level,workshop.materials[m].width+'×'+workshop.materials[m].height,label(supplies.get(m))]));
line('皮甲、铜脊甲和海龟壳分别用皮革、铜脊背甲和海龟鳞甲。普通弓和鱼竿用线，刷子用铜锭，打火石用燧石，三叉戟用海晶碎片，重锤用旋风棒。普通弩、剪刀和锁链甲用铁锭。杆柄按底材保养，'+label(mod('rime_long_shaft'))+'与'+label(mod('censer_short_grip'))+'用钢锭，'+label(mod('brand_long_shaft'))+'用赤钢锭。专用衬里用皮革。');
line('**通修**　铁砧上的主件还可以用'+universal.map(label).join('、')+'修理，高阶主件同样有效。握把、绑带、衬里及剑格仍要匹配自己的材料。野外把修补材料放副手，主手拿装备潜行使用，可消耗 1 份把一个严重损坏的部件补到约 20% 耐久。');
line('### 装备拆解');
line('装配台六个相邻面中任一面放砂轮，即可拆解一件模块装备，返还其保存的 3 或 4 件部件。旧式三件剑只返还原三件。弹药已装填的弩、携带容器数据的装备无法回收。先在背包里为每个返还物各留 1 个空格。');
line('基础装配台可回收以下原版装备，每件只返还 1 个对应主件。损伤按比例向上取整，盔甲保留纹饰，原装备的附魔与自定义名称不会移到主件上。');
table(['原版装备 ×1','返还 ×1','原版装备 ×1','返还 ×1'],Array.from({length:Math.ceil(salvaged.size/2)},(_,i)=>[0,1].flatMap(j=>{
  const record=[...salvaged][i*2+j];
  return record?[label(record[1]),label(record[0])]:['',''];
})));
line('## 材料索引');
line('共 '+stocks.length+' 种投入项，含配方原料、装配选项及野外加工和维护用品。来源列的 R 编号是制作方法，用途列的 R 编号是消耗该材料的配方。必选格与可选格按每条配方做一次汇总。一个候选可以出现在多格，不能将各材料的可选格数相加当作总消耗。标签按一个独立条目计数。');
table(['类别','投入项数','必选格','可选格','可制作的不同产物 ID'],categories.map(k=>{
  const set=reverse.filter(a=>a[0]===k);
  return [k,set.length,set.reduce((s,a)=>s+a[3],0),set.reduce((s,a)=>s+a[4],0),[...outputs.keys()].filter(id=>category(id)===k).length];
}));
line('战利品表列出可能来源，同一来源可能有条件、随机权重或阶段限制。酋长、守卫、英雄和探索奖励还受有效击杀、首次结算、战利品规则等影响。');
for(const k of categories){
  const set=reverse.filter(a=>a[0]===k);
  if(!set.length) continue;
  line('### '+k);
  table(['材料','获取','必选格','可选格','用途'],set.map(row=>row.slice(1)));
}
line('## 逐条配方');
line('字母对应摆放格，斜线分行，· 代表空格。〔甲／乙〕表示这一格二选一。＊ 表示配方严格校验物品组件，未另标条件时请用原始物品。锻造按模板、底材、附加材料排列。炉类时间以每秒 20 刻计。');
line('编号后保留数据包路径。本模组路径省略 '+code(ns+':')+'，原版替换保留 '+code('minecraft:')+'。请以产物栏为准，部分寒铁配方沿用旧文件名。');
for(const k of categories){
  const set=catalog.filter(r=>category(r.out)===k);
  if(!set.length) continue;
  line('### '+k+'配方（'+set.length+' 条）');
  table(['编号','产物','方式／摆法','投入','配方路径'],set.map(r=>[r.no,r.product+'×'+r.count,methods[r.type]+(r.shape?' '+r.shape:'')+(r.time?' '+r.time/20+' 秒':''),combine(r),code(r.id.replace(ns+':',''))]));
}
line('## 核对范围');
line('随模组禁用的 '+disabled.length+' 条配方覆盖不产生物品，未计入上面的启用配方。');
line(disabled.sort().map(code).join('、'));
line('从项目根目录运行 '+code('node tools/audit_materials.cjs')+' 重新生成本页。加 '+code('--check')+' 可只核对文件和规则。脚本读取资源目录下全部配方和 '+tables.size+' 张战利品表、中文名称、工坊参数及装配、回收、交易等源码。服务器额外数据包、其他模组对标签的扩展和实际掉率以游戏为准。');
line('检查范围包括冶炼批量、同色钢金对应、寒铁熔剂、稀有材料直合、高阶部件主材、绷带的药材替代、战利品直出及制式装备回收。源码路径为静态核对，不能覆盖任意运行时事件。');
for(const k of missing) warn('缺少中文名称 '+k);
if(issues.size) line('### 需要复查的路径',...[...issues].map(s=>'- '+s));
else line('本次扫描未发现以上检查项异常。');
const markdown=out.join('\n');
const check=process.argv.includes('--check');
if(check) {
  if(!fs.existsSync(doc)||fs.readFileSync(doc,'utf8').replace(/\r\n/g,'\n')!==markdown) { console.error('手册与当前数据不一致，请重新生成。'); process.exitCode=1; }
} else fs.writeFileSync(doc,markdown);
console.log((check?'核对':'生成')+' docs/MATERIALS-'+version+'.md：'+all.size+' 条配方，'+stocks.length+' 种投入项，'+blueprints.length+' 种模板，'+salvaged.size+' 种回收，'+issues.size+' 项待核。');
if(issues.size) { for(const s of issues) console.error('· '+s); process.exitCode=1; }
