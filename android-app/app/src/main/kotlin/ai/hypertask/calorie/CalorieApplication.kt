package ai.hypertask.calorie

import ai.hypertask.calorie.di.AppContainer
import android.app.Application

class CalorieApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
