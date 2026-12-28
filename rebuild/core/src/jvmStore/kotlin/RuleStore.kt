package yuedu

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

data class RuleHit(val id:String,val kind:String,val hits:Int,val before:String,val after:String)
data class RulePreview(val rules:Rules,val hits:List<RuleHit>,val sampleLines:Int)

// Validated immutable snapshots. Parsing a candidate never touches the committed file.
class RuleStore(val root:File) {
    private val dir=File(root,"rules").apply{mkdirs()}
    private fun file(book:String?)=File(dir,if(book==null) "global.json" else "$book.json")
    fun exists(book:String?=null):Boolean=file(book).isFile
    fun export(book:String?=null):String?=file(book).takeIf{it.isFile}?.readText()
    fun load(book:String?=null):Rules{
        val text=export(book)?:export()?:DEFAULT
        return Rules.load(text)
    }
    companion object {
        val DEFAULT="""{"version":1,"rules":[
        {"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^[　 \\t]*(第[零〇一二三四五六七八九十百千万两0-9]+[章节卷回篇]|序章|楔子|尾声|后记|番外).{0,36}$"},
        {"id":"en","kind":"chapter","order":20,"pattern":"(?i)^chapter +[0-9]+.{0,40}$"},
        {"id":"heading-space","kind":"title","order":30,"pattern":"^[　 \\t]+","replacement":""},
        {"id":"example-ad","kind":"body","order":40,"enabled":false,"literal":true,"pattern":"【示例广告】","replacement":""},
        {"id":"private-fix","kind":"body","book":"demo","order":50,"literal":true,"pattern":"错別字","replacement":"错别字"}
    ]}"""
    }
    fun parse(json:String):Rules=Rules.load(json)
    fun preview(json:String,sample:List<RawLine>,book:String):RulePreview{
        val rules=parse(json)
        val counts=LinkedHashMap<String,Int>()
        val examples=LinkedHashMap<String,Pair<String,String>>()
        for(l in sample){
            val (line,ids)=rules.audit(l.text,l.start,book)
            for(id in ids){
                counts[id]=(counts[id]?:0)+1
                if(!examples.containsKey(id)) examples[id]=l.text to line.text
            }
        }
        val hits=counts.map{(id,n)->
            val ex=examples.getValue(id)
            RuleHit(id,rules.kindOf(id)?:"body",n,ex.first,ex.second)
        }
        return RulePreview(rules,hits,sample.size)
    }
    fun commit(json:String,book:String?=null):Rules{
        val rules=parse(json)
        val f=file(book); val tmp=File(f.absolutePath+".tmp")
        tmp.writeText(json)
        Files.move(tmp.toPath(),f.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        return rules
    }
}
