import {DatabaseSync} from 'node:sqlite'
const db=new DatabaseSync(process.argv[2],{readOnly:true})
const tables=process.argv[3]?process.argv[3].split(','):['book','edition','local_file','chapter','checkpoint','bookmark','reading_session']
for(const t of tables){
  console.log('== '+t)
  for(const row of db.prepare(`SELECT * FROM ${t}`).all()) console.log(JSON.stringify(row))
}
db.close()
