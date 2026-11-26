package com.example.first_cafe_pos_saiful.data.time

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.cafepos.core.api.NetworkStatus

/** The fake API refuses calls when the phone has no network, like a real backend would be unreachable. */
class AndroidNetworkStatus(context: Context) : NetworkStatus {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    override fun isOnline(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
