package io.legado.app.web

import fi.iki.elonen.NanoWSD
import io.legado.app.service.WebService

/**
 * 纯本地版：书源/RSS 调试 websocket 已移除，仅保留服务保活逻辑
 */
class WebSocketServer(port: Int) : NanoWSD(port) {

    override fun openWebSocket(handshake: IHTTPSession): WebSocket? {
        WebService.serve()
        return null
    }
}