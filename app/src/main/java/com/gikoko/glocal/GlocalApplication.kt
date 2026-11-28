package com.gikoko.glocal

import android.app.Application
import com.gikoko.glocal.core.database.GlocalDatabase

class GlocalApplication : Application() {
    val database by lazy { GlocalDatabase.create(this) }
}
