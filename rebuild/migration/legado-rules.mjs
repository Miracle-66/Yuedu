// Produces disabled candidates only. Review report before enabling each row.
import {readFileSync} from 'node:fs'
const [kind,file]=process.argv.slice(2)
if(!['toc','replace'].includes(kind)||!file) throw Error('node legado-rules.mjs toc|replace file.json')
const rules=[]
for(const [i,r] of JSON.parse(readFileSync(file,'utf8').replace(/^\uFEFF/, '')).entries()){
  const toc=kind==='toc', pattern=toc?r.rule:r.pattern
  const literal=!toc && r.isRegex===false
  const targets=toc?['chapter']:[...(r.scopeTitle?['title']:[]),...(r.scopeContent!==false?['body']:[])]
  const id=`${kind}-${r.id??i}-${i}`
  if(!pattern || !targets.length || r.scope || r.excludeScope || (!literal && /\(\?[=!<]|\\[1-9]/.test(pattern)) || /\$\d|[\r\n]/.test(r.replacement||'')){
    console.error('REVIEW',id,r.name); continue
  }
  for(const target of targets) rules.push({id:id+'-'+target,kind:target,enabled:false,order:r.serialNumber??r.order??i,pattern,literal,replacement:r.replacement??''})
}
console.log(JSON.stringify({version:1,rules},null,2))
