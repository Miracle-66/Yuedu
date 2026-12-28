package yuedu

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import yuedu.db.LibraryDatabase

fun libraryDriver(context:Context,name:String="yuedu.db"):SqlDriver =
    AndroidSqliteDriver(LibraryDatabase.Schema,context,name)
