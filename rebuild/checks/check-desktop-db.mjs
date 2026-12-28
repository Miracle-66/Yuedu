import {DatabaseSync} from 'node:sqlite'
import os from 'node:os'
import path from 'node:path'

const file = path.join(os.homedir(), '.yuedu', 'library.db')
const db = new DatabaseSync(file, {readOnly: true})
const uv = db.prepare('PRAGMA user_version').get()
console.log('user_version=' + (uv.user_version ?? JSON.stringify(uv)))
const names = db.prepare("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").all().map(r => r.name)
console.log('tables=' + names.join(','))
for (const t of names) {
  const c = db.prepare('SELECT COUNT(*) AS c FROM ' + t).get().c
  console.log(t + '=' + c)
}
const cp = db.prepare('SELECT profile, edition, state_json FROM checkpoint').all()
for (const r of cp) console.log('checkpoint ' + r.profile + ' ' + r.edition.slice(0, 12) + ' pos=' + JSON.parse(r.state_json).pos + ' rev=' + JSON.parse(r.state_json).rev + ' dirty=' + JSON.parse(r.state_json).dirty)
db.close()
