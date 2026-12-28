package yuedu

import java.io.File

// Read-only access to a copied legacy database. Platform factories live in desktopMain/androidMain.
interface LegacyDb : AutoCloseable {
    fun rows(sql:String, args:List<String> = emptyList()):List<Map<String,String?>>
}

data class BookCandidate(
    val source:String, val oldId:String, val title:String, val author:String,
    val bodyPath:String?, val format:String, val bookmarkCount:Int, val statsMs:Long,
    val status:String, val reason:String? = null
)
data class BookmarkCandidate(
    val oldId:String, val bookOldId:String, val bookName:String, val chapterName:String,
    val bookText:String, val label:String, val status:String
)
data class StatsCandidate(
    val deviceId:String, val bookName:String, val activeMs:Long, val lastReadMs:Long,
    val bookOldId:String?, val status:String
)
data class MigrationPreview(
    val books:List<BookCandidate>, val bookmarks:List<BookmarkCandidate>, val stats:List<StatsCandidate>
)
data class MigrationReport(
    val booksImported:Int, val booksReused:Int, val bookmarksImported:Int, val sessionsMerged:Int,
    val skipped:List<String>, val pending:List<String>
)

// One-time read-only import of a legacy library copy. Books go through the unified importTxt;
// bookmarks are located by their quoted text; stats merge idempotently by session id.
// Never touches checkpoint/token/queue/revision and never writes the cloud.
class LegacyMigration(private val repo:LibraryRepository, private val rules:Rules) {
    private val q get() = repo.db.libraryQueries

    private fun resolveBody(bookUrl:String, title:String, bodiesDir:File?):File? {
        val direct=File(bookUrl); if(direct.isFile) return direct
        if(bodiesDir!=null){
            val byName=File(bodiesDir,File(bookUrl).name); if(byName.isFile) return byName
            val byTitle=File(bodiesDir,"$title.txt"); if(byTitle.isFile) return byTitle
        }
        return null
    }

    fun previewLegado(dbFile:File, bodiesDir:File? = null):MigrationPreview {
        val books=ArrayList<BookCandidate>()
        val bookmarks=ArrayList<BookmarkCandidate>()
        val stats=ArrayList<StatsCandidate>()
        openLegacyDb(dbFile).use{ db ->
            val bookRows=db.rows("SELECT bookUrl, name, author FROM books")
            val bmRows=db.rows("SELECT time, bookName, bookAuthor, chapterName, bookText, content FROM bookmarks")
            val rrRows=db.rows("SELECT deviceId, bookName, readTime, lastRead FROM readRecord")
            for(r in bookRows){
                val bookUrl=r["bookUrl"]?:""; val name=r["name"]?:""; val author=r["author"]?:""
                val ext=bookUrl.substringAfterLast('.')
                val localTxt=ext.equals("txt",true) && !bookUrl.startsWith("http") && !bookUrl.startsWith("content:")
                val body=if(localTxt) resolveBody(bookUrl,name,bodiesDir) else null
                val bmCount=bmRows.count{it["bookName"]==name}
                val statsMs=rrRows.filter{it["bookName"]==name}.sumOf{(it["readTime"]?:"0").toLongOrNull()?:0L}
                val imported=q.importedTarget("legado-book",bookUrl).executeAsOneOrNull()!=null
                val status:String; val reason:String?
                when{
                    imported->{status="imported";reason=null}
                    !localTxt->{status="skip";reason="非本地 TXT（$ext）"}
                    body==null->{status="review";reason="正文缺失"}
                    else->{status="ready";reason=null}
                }
                books.add(BookCandidate("legado",bookUrl,name,author,body?.absolutePath,if(localTxt)"txt" else ext,bmCount,statsMs,status,reason))
            }
            for(r in bmRows){
                val time=r["time"]?:""; val bookName=r["bookName"]?:""
                val book=books.firstOrNull{it.title==bookName}
                val content=r["content"]?:""; val chapterName=r["chapterName"]?:""
                val status=if(q.importedTarget("legado-bookmark",time).executeAsOneOrNull()!=null)"imported" else "pending"
                bookmarks.add(BookmarkCandidate(time,book?.oldId?:"",bookName,chapterName,r["bookText"]?:"",content.ifBlank{chapterName},status))
            }
            for(r in rrRows){
                val deviceId=r["deviceId"]?:""; val bookName=r["bookName"]?:""
                val activeMs=(r["readTime"]?:"0").toLongOrNull()?:0L
                val lastRead=(r["lastRead"]?:"0").toLongOrNull()?:0L
                val matches=books.filter{it.title==bookName && it.format=="txt"}
                val single=matches.singleOrNull()
                val status=if(single!=null && (single.status=="ready"||single.status=="imported"))"ready" else "ambiguous"
                stats.add(StatsCandidate(deviceId,bookName,activeMs,lastRead,single?.oldId,status))
            }
        }
        return MigrationPreview(books,bookmarks,stats)
    }

    fun executeLegado(
        preview:MigrationPreview,
        confirmEncoding:(String,String)->Boolean = {_,_->false},
        onProgress:(String)->Unit = {}
    ):MigrationReport {
        var booksImported=0; var booksReused=0; var bookmarksImported=0; var sessionsMerged=0
        val skipped=ArrayList<String>(); val pending=ArrayList<String>()
        for(b in preview.books){
            when(b.status){
                "skip"->skipped.add("${b.title}：${b.reason}")
                "review"->pending.add("${b.title}：${b.reason}")
                "imported"->{}
                "ready"->{
                    if(q.importedTarget("legado-book",b.oldId).executeAsOneOrNull()!=null) continue
                    val res=try{
                        repo.importTxt(File(b.bodyPath!!),title=b.title,rules=rules,confirm=confirmEncoding)
                    }catch(e:NeedsConfirmation){ pending.add("${b.title}：编码待确认 ${e.encoding}"); continue }
                    q.markImported("legado-book",b.oldId,res.bookId)
                    if(res.reused) booksReused++ else booksImported++
                    onProgress("书 ${b.title}")
                    val bf=repo.open(res.edition) ?: continue
                    for(bm in preview.bookmarks.filter{it.bookOldId==b.oldId}){
                        if(q.importedTarget("legado-bookmark",bm.oldId).executeAsOneOrNull()!=null) continue
                        val text=bm.bookText.trim()
                        if(text.isEmpty()){ pending.add("书签 ${bm.chapterName}：空摘文"); continue }
                        val hits=searchBook(bf,text,limit=2)
                        if(hits.size==1){
                            val id="mig-legado-bm-${bm.oldId}"
                            if(q.bookmarkById(id).executeAsOneOrNull()==null){
                                repo.db.transaction{
                                    q.insertBookmark(id,res.edition,hits[0].pos.toLong(),bm.label)
                                    q.markImported("legado-bookmark",bm.oldId,id)
                                }
                                bookmarksImported++
                            }else q.markImported("legado-bookmark",bm.oldId,id)
                        }else pending.add("书签 ${bm.chapterName}：${if(hits.isEmpty())"未找到" else "多处匹配"}摘文")
                    }
                }
            }
        }
        for(s in preview.stats){
            if(s.status!="ready"){ if(s.status=="ambiguous") pending.add("统计 ${s.bookName}：同名不确定"); continue }
            val bookId=q.importedTarget("legado-book",s.bookOldId!!).executeAsOneOrNull() ?: continue
            val id="mig-legado-${s.deviceId}-${s.bookName}"
            val started=(s.lastReadMs-s.activeMs).coerceAtLeast(0L)
            val device="legado:${s.deviceId}"
            repo.db.transaction{
                val cur=q.sessionById(id).executeAsOneOrNull()
                if(cur==null){ q.upsertSession(id,bookId,device,started,s.activeMs); sessionsMerged++ }
                else if(s.activeMs>cur.active_ms){ q.upsertSession(id,bookId,device,cur.started_ms,s.activeMs); sessionsMerged++ }
                q.markImported("legado-stats","${s.deviceId}|${s.bookName}",id)
            }
        }
        return MigrationReport(booksImported,booksReused,bookmarksImported,sessionsMerged,skipped,pending)
    }
}