package famiro.client

import android.app.Application
import kotlinx.coroutines.MainScope

class FamiroApp : Application() {
    val controller: Controller by lazy { Controller(this, MainScope()) }
}
