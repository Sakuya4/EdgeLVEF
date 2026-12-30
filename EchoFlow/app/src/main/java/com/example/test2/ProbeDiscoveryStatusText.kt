package com.example.test2

object ProbeDiscoveryStatusText {
    fun idle(): String {
        return "請開啟探頭電源，再按「搜尋探頭」。"
    }

    fun requestingPermission(): String {
        return "正在請求 Wi-Fi / 位置權限，用於搜尋 Wi-Fi Direct 探頭。"
    }

    fun finding(): String {
        return "正在搜尋探頭。若列表沒有出現，請確認探頭電源、Wi-Fi Direct 與定位權限。"
    }

    fun stopped(): String {
        return "已停止搜尋探頭。"
    }

    fun permissionDenied(permission: String): String {
        return "權限未允許：$permission。無法搜尋 Wi-Fi Direct 探頭。"
    }

    fun discovered(count: Int): String {
        return if (count <= 0) {
            "搜尋中，尚未找到探頭。"
        } else {
            "已找到 ${count} 個探頭。請按「連接探頭」，依提示輸入授權碼。"
        }
    }
}
