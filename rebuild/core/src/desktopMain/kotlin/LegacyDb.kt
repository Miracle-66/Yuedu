package yuedu

import java.io.File
import java.sql.DriverManager
import java.util.Properties

// Read-only open of a copied legacy SQLite file via the bundled xerial sqlite-jdbc.
// open_mode=1 == SQLITE_OPEN_READONLY; no schema is created and no pragma is written.
fun openLegacyDb(file:File):LegacyDb {
    val props=Properties().apply{ put("open_mode","1") }
    val conn=DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}",props)
    return object:LegacyDb {
        override fun rows(sql:String,args:List<String>):List<Map<String,String?>> {
            val ps=conn.prepareStatement(sql)
            args.forEachIndexed{i,v->ps.setString(i+1,v)}
            val rs=ps.executeQuery()
            val md=rs.metaData; val n=md.columnCount
            val out=ArrayList<Map<String,String?>>()
            while(rs.next()){
                val m=LinkedHashMap<String,String?>()
                for(i in 1..n) m[md.getColumnLabel(i)]=rs.getString(i)
                out.add(m)
            }
            rs.close(); ps.close()
            return out
        }
        override fun close(){ conn.close() }
    }
}