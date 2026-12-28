package yuedu

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import yuedu.db.LibraryDatabase

fun libraryDriver(file:File):SqlDriver {
    val fresh=!file.exists()
    file.parentFile?.mkdirs()
    val driver=JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
    if(fresh) LibraryDatabase.Schema.create(driver)
    driver.execute(null,"PRAGMA foreign_keys=ON",0)
    return driver
}
