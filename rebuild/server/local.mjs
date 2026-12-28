import {DatabaseSync} from 'node:sqlite'
import {createServer} from 'node:http'
import {readFileSync} from 'node:fs'
import worker from './worker.mjs'
const TOKEN=process.env.TOKEN
if(!TOKEN) throw Error('Set TOKEN')
const db=new DatabaseSync(process.env.DB_FILE || 'yuedu.sqlite')
db.exec(readFileSync(new URL('./schema.sql',import.meta.url),'utf8'))
const DB={prepare:sql=>({bind:(...args)=>({first:()=>db.prepare(sql).get(...args)})})}
createServer(async(req,res)=>{
  try {
    let body=''
    for await(const chunk of req){body+=chunk;if(body.length>1024){res.writeHead(413).end();return}}
    const r=await worker.fetch(new Request('http://localhost'+req.url,{method:req.method,headers:req.headers,body:body||undefined}),{DB,TOKEN})
    res.writeHead(r.status,Object.fromEntries(r.headers)).end(await r.text())
  } catch {res.writeHead(500).end()}
}).listen(Number(process.env.PORT||8787),'127.0.0.1')
