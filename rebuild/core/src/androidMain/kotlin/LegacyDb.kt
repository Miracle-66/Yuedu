package yuedu

import android.database.sqlite.SQLiteDatabase
import java.io.File

// Read-only open of a copied legacy SQLite file via the Android framework (guaranteed read-only).
fun openLegacyDb(file:File):LegacyDb {
    val db=SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY)
    return object:LegacyDb {
        override fun rows(sql:String,args:List<String>):List<Map<String,String?>> {
            val c=db.rawQuery(sql,args.toTypedArray())
            val names=c.columnNames
            val out=ArrayList<Map<String,String?>>()
            while(c.moveToNext()){
                val m=LinkedHashMap<String,String?>()
                for(i in names.indices) m[names[i]]=if(c.isNull(i)) null else c.getString(i)
                out.add(m)
            }
            c.close()
            return out
        }
        override fun close(){ db.close() }
    }
}