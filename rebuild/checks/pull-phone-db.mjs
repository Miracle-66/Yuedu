import {execFileSync} from 'node:child_process'
import {DatabaseSync} from 'node:sqlite'
import fs from 'node:fs'
const out=process.argv[2]||'build-logs/phone-p2.db'
const buf=execFileSync('adb',['exec-out','run-as','dev.personal.yuedu','cat','databases/yuedu.db'],{maxBuffer:256*1024*1024})
fs.writeFileSync(out,buf)
const db=new DatabaseSync(out,{readOnly:true})
for(const t of ['book','imported','bookmark','reading_session']){
  console.log('== '+t)
  for(const r of db.prepare('select * from '+t).all()) console.log(JSON.stringify(r))
}
db.close()
