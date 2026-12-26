const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {createTxtSyncServer}=require('./txtSyncServer');
test('failed create/update cannot be acknowledged or replayed as successful',async t=>{
  const dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'v7-'));
  const filePath=path.join(dir,'data.json');
  const make=()=>createTxtSyncServer({filePath,host:'127.0.0.1',port:0,token:'demo'});
  let s=make();let info=await s.start();
  t.after(async()=>{await s.stop();fs.rmSync(dir,{recursive:true,force:true})});
  const req=(base)=>fetch(`http://127.0.0.1:${info.port}/v1/txt/1/${'a'.repeat(64)}`,{
    method:base===undefined?'GET':'PUT',headers:{Authorization:'Bearer demo'},
    body:base===undefined?undefined:JSON.stringify({baseRevision:base,offset:base+10,totalLength:100,mutationId:'id'+base})});
  for(const rev of [0,1]){
    const rename=fs.renameSync;
    try {
      fs.renameSync=()=>{throw Error('disk fault')};
      assert.equal((await req(rev)).status,503);assert.equal((await req(rev)).status,503);
      const read=await req(); if(!rev)assert.equal(read.status,404);else assert.equal((await read.json()).revision,rev);
    }finally{fs.renameSync=rename}
    assert.equal((await req(rev)).status,rev===0?201:200);
    await s.stop();s=make();info=await s.start();assert.equal((await (await req()).json()).revision,rev+1);
  }
  await s.stop();fs.writeFileSync(filePath,'{');await assert.rejects(make().start());
});
