import {DatabaseSync} from 'node:sqlite'
import fs from 'node:fs'
import path from 'node:path'

const out=process.argv[2]||'build-logs/legacy'
const base=process.argv[3]||'/data/user/0/dev.personal.yuedu/files/legacy'
fs.mkdirSync(out,{recursive:true})
const b1='第1章 起\n春天来了，万物复苏。\n街口的早餐铺子刚开门。\n第2章 承\n午后的图书馆安静。\n'
const b2='第1章 乙\n山径两侧的树把天空剪成细长的条。\n unique-乙句 \n'
fs.writeFileSync(path.join(out,'book1.txt'),b1,'utf8')
fs.writeFileSync(path.join(out,'book2.txt'),b2,'utf8')
const dbPath=path.join(out,'legado.db')
if(fs.existsSync(dbPath)) fs.unlinkSync(dbPath)
const db=new DatabaseSync(dbPath)
db.exec(`CREATE TABLE books(bookUrl TEXT PRIMARY KEY, name TEXT, author TEXT, durChapterIndex INTEGER, durChapterPos INTEGER);
CREATE TABLE bookmarks(time INTEGER PRIMARY KEY, bookName TEXT, bookAuthor TEXT, chapterIndex INTEGER, chapterPos INTEGER, chapterName TEXT, bookText TEXT, content TEXT);
CREATE TABLE readRecord(deviceId TEXT, bookName TEXT, readTime INTEGER, lastRead INTEGER, PRIMARY KEY(deviceId,bookName));`)
const ib=db.prepare('INSERT INTO books(bookUrl,name,author,durChapterIndex,durChapterPos) VALUES(?,?,?,?,?)')
ib.run(base+'/book1.txt','迁移书一','作者A',0,0)
ib.run(base+'/book2.txt','迁移书二','作者B',0,0)
ib.run('http://example.com/remote.epub','远程EPUB','作者C',0,0)
const bm=db.prepare('INSERT INTO bookmarks(time,bookName,bookAuthor,chapterIndex,chapterPos,chapterName,bookText,content) VALUES(?,?,?,?,?,?,?,?)')
bm.run(1001,'迁移书一','作者A',0,5,'第1章','万物复苏','春天的书签')
bm.run(1002,'迁移书二','作者B',0,3,'第1章','unique-乙句','乙的书签')
const rr=db.prepare('INSERT INTO readRecord(deviceId,bookName,readTime,lastRead) VALUES(?,?,?,?)')
rr.run('phoneDev1','迁移书一',120000,1700000120000)
rr.run('phoneDev1','迁移书二',45000,1700000045000)
db.close()
console.log('fixture at',out,'base',base)
console.log('books=3 (2 txt ready, 1 epub skip), bookmarks=2, readRecord=2')
