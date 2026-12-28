const reply = (data, status=200) => Response.json(data,{status, headers:{'Cache-Control':'no-store'}})
const id = s => typeof s === 'string' && /^[a-zA-Z0-9_-]{1,80}$/.test(s)
export default {async fetch(req,env){
  if (!env.TOKEN || req.headers.get('Authorization') !== `Bearer ${env.TOKEN}`) return reply({},401)
  const edition = new URL(req.url).pathname.match(/^\/v1\/progress\/(v1-[0-9a-f]{64})$/)?.[1]
  if (!edition) return reply({},404)
  const query = (sql,...args) => env.DB.prepare(sql).bind(edition,...args).first()
  const latest = () => query('SELECT * FROM progress WHERE edition=? ORDER BY rev DESC LIMIT 1')
  if (req.method==='GET') return reply(await latest() ?? {edition,rev:0,pos:0,size:0})
  if (req.method!=='POST') return reply({},405)
  const text=await req.text()
  if (text.length>1024) return reply({},413)
  let body
  try {body=JSON.parse(text)} catch {return reply({},400)}
  if (!body || Object.keys(body).sort().join()!=='base,device,op,pos,size') return reply({},400)
  const {base,pos,size,device,op}=body
  if (![base,pos,size].every(n=>Number.isInteger(n)&&n>=0&&n<2147483647) || !size || pos>size || !id(device)||!id(op)) return reply({},400)
  // One SQLite statement checks the head and appends. Unique keys guard retries and races.
  const row=await query(`INSERT OR IGNORE INTO progress(edition,rev,pos,size,device,op)
    SELECT ?,?,?,?,?,? WHERE ?=COALESCE((SELECT MAX(rev) FROM progress WHERE edition=?),0)
    AND (?=0 OR EXISTS(SELECT 1 FROM progress WHERE edition=? AND rev=? AND size=?)) RETURNING *`,
    base+1,pos,size,device,op,base,edition,base,edition,base,size)
  if (row) return reply(row)
  const old=await query('SELECT * FROM progress WHERE edition=? AND op=?',op)
  if (old) return old.rev===base+1 && old.pos===pos && old.size===size && old.device===device ? reply(old) : reply({},422)
  return reply(await latest(),409)
}}
