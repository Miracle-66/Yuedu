import {createHash} from 'node:crypto'
import {readFileSync, existsSync} from 'node:fs'
import path from 'node:path'

const manifestPath = process.argv[2]
const repoRoot = process.argv[3]
const stagingRoot = process.argv[4]
const manifest = JSON.parse(readFileSync(manifestPath, 'utf8'))
const sha = (file) => existsSync(file) ? createHash('sha256').update(readFileSync(file)).digest('hex') : null
let ok = 0, beforeMismatch = 0, afterMismatch = 0
for (const entry of manifest) {
  const rel = entry.path.replace(/^rebuild\//, '')
  const target = path.join(repoRoot, rel)
  const staged = path.join(stagingRoot, entry.path)
  const nowHash = sha(target)
  const zipHash = sha(staged)
  const beforeOk = entry.before === null ? nowHash === null : nowHash === entry.before
  const afterOk = zipHash === entry.after
  if (!afterOk) { afterMismatch++; console.log('ZIP_HASH_MISMATCH ' + entry.path) }
  if (!beforeOk) { beforeMismatch++; console.log('BEFORE_MISMATCH ' + entry.path + ' now=' + (nowHash ? nowHash.slice(0, 12) : 'null') + ' expected=' + (entry.before ? entry.before.slice(0, 12) : 'null')) }
  if (beforeOk && afterOk) ok++
}
console.log(`entries=${manifest.length} ok=${ok} before_mismatch=${beforeMismatch} zip_mismatch=${afterMismatch}`)
