package app.elara.tv

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Theme.apply()
        CrashLog.install(this)
        Repo.init(this)
        Images.init(this)
    }
}
