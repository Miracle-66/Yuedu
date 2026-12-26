import assert from 'node:assert/strict';
import * as q from '../../src/utils/reader/txtProgressSync.ts';
import server from '../txtSyncServer.js';
import {mkdtempSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
const dir=mkdtempSync(join(tmpdir(),'yuedu-two-services-'));
const cache=new Map();globalThis.localStorage={getItem:k=>cache.get(k)??null,setItem:(k,v)=>cache.set(k,v),removeItem:k=>cache.delete(k)};
const hash='a'.repeat(64),token='demo',host='127.0.0.1';
const services=[18793,18794].map(port=>server.createTxtSyncServer({port,host,token,filePath:join(dir,port+'.json')}));
const configure=(port,deviceId)=>q.configureTxtSync({baseUrl:`http://${host}:${port}`,deviceId,token});
const mark=offset=>q.markLocalTxtProgress({bookKey:'book',contentHash:hash,normalizeVersion:1,offset,totalLength:1000});
const read=async()=>console.log('B',await (await fetch(`http://${host}:18794/v1/txt/1/${hash}`,{headers:{Authorization:'Bearer demo'}})).json());
export async function runTwoServices() {
  const { rmSync } = await import('node:fs');
  try {
    for(const s of services) await s.start();
    q.setTxtSyncNamespace('phone');configure(18794,'phone');mark(95);await q.syncTxtBook('book');
    const bAfterPhone = await (await fetch(`http://${host}:18794/v1/txt/1/${hash}`,{headers:{Authorization:'Bearer '+token}})).json();
    assert.equal(bAfterPhone.offset, 95);
    q.setTxtSyncNamespace('pc');configure(18793,'pc');mark(10);await q.syncTxtBook('book');mark(50);
    configure(18794,'pc');
    const summary = await q.checkTxtSyncAll();
    const bAfterSwitch = await (await fetch(`http://${host}:18794/v1/txt/1/${hash}`,{headers:{Authorization:'Bearer '+token}})).json();
    assert.equal(bAfterSwitch.offset, 95, 'switching to service B must not overwrite B offset 95');
    assert.equal(summary.conflicts, 1);
    assert.equal(summary.uploaded, 0);
    console.log('PASS two-services: B stayed offset 95, 1 conflict, 0 uploads');
  } finally {
    await Promise.all(services.map(s=>s.stop()));
    rmSync(dir, { recursive: true, force: true });
  }
}

if (process.argv[1] && process.argv[1].endsWith('two-services.mjs')) await runTwoServices();
