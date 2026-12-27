package com.orbytedev.tvtimer.core.auth

import com.orbytedev.tvtimer.core.AuthData
import com.orbytedev.tvtimer.core.AuthStore

class FakeAuthStore(var data: AuthData? = null) : AuthStore {
    override fun load(): AuthData? = data
    override fun save(data: AuthData) {
        this.data = data
    }
}
