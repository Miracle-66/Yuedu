import {execFileSync} from 'node:child_process'
const ADB='adb'
function sh(args,opts={}){ return execFileSync(ADB,args,{encoding:'utf8',maxBuffer:64*1024*1024,...opts}) }
function dump(){
  sh(['shell','uiautomator','dump','/sdcard/ui.xml'],{stdio:'pipe'})
  const xml=sh(['shell','cat','/sdcard/ui.xml'])
  const nodes=[]
  for(const m of xml.matchAll(/<node[^>]*>/g)){
    const tag=m[0]
    const text=(tag.match(/ text="([^"]*)"/)||[])[1]||''
    const desc=(tag.match(/ content-desc="([^"]*)"/)||[])[1]||''
    const cls=(tag.match(/ class="([^"]*)"/)||[])[1]||''
    const clk=/clickable="true"/.test(tag)
    const b=(tag.match(/ bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)||[])
    if(!b.length) continue
    const [x1,y1,x2,y2]=[+b[1],+b[2],+b[3],+b[4]].map(Number)
    nodes.push({text,desc,cls,clk,x1,y1,x2,y2,cx:Math.round((x1+x2)/2),cy:Math.round((y1+y2)/2)})
  }
  return nodes
}
const [cmd,...rest]=process.argv.slice(2)
if(cmd==='list'){
  const nodes=dump().filter(n=>n.text||n.desc)
  for(const n of nodes) console.log(`${n.cls.split('.').pop()} "${n.text||n.desc}" [${n.x1},${n.y1}][${n.x2},${n.y2}] center=${n.cx},${n.cy}`)
}else if(cmd==='tap'){
  const want=rest.join(' ')
  const nodes=dump()
  const hit=nodes.find(n=>n.text===want)||nodes.find(n=>n.text.includes(want))
  if(!hit){ console.error('NOT FOUND: '+want); process.exit(1) }
  console.log(`tap "${hit.text}" at ${hit.cx},${hit.cy}`)
  sh(['shell','input','tap',String(hit.cx),String(hit.cy)])
}else if(cmd==='tapxy'){
  sh(['shell','input','tap',rest[0],rest[1]])
  console.log(`tap ${rest[0]},${rest[1]}`)
}else if(cmd==='swipe'){
  sh(['shell','input','swipe',rest[0],rest[1],rest[2],rest[3],rest[4]||'300'])
  console.log('swiped')
}else if(cmd==='text'){
  // type via AdbKeyboard broadcast base64
  const b64=Buffer.from(rest.join(' '),'utf8').toString('base64')
  sh(['shell','am','broadcast','-a','ADB_INPUT_B64','--es','msg',b64])
  console.log('typed')
}else{ console.error('usage: list | tap <text> | tapxy x y | swipe x1 y1 x2 y2 [ms] | text <s>'); process.exit(2) }
