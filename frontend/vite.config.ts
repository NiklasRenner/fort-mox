import react from '@vitejs/plugin-react'
import http from 'node:http'
import https from 'node:https'
import os from 'node:os'
import path from 'node:path'
import type { Plugin } from 'vite'
import { defineConfig } from 'vitest/config'
import { phoneCert } from './phoneCert.ts'

// The backend is a separate app on :8080. In dev, /api is proxied there so the browser sees one origin.
// host: true listens on every network interface, so a phone on the same Wi-Fi can open the Network address Vite
// prints (http://<PC's LAN IP>:5173). Its /api calls go through this proxy, so the backend itself can stay local.
export default defineConfig({
  plugins: [react(), phonePorts()],
  server: {
    port: 5173,
    host: true,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        // To the browser these calls are same-origin. Dropping Origin keeps the backend's CORS check (meant for
        // pages on other sites) from refusing uploads made from a phone, whose address isn't localhost.
        configure: (proxy) => proxy.on('proxyReq', (req) => req.removeHeader('origin')),
      },
    },
  },
  test: {
    environment: 'node',
  },
})

/**
 * A phone browser only gives a web page the live camera over https. Next to the normal http://localhost:5173 (which
 * the PC keeps using, without certificate warnings), this serves the same dev server on https://<PC's LAN IP>:5174
 * with a certificate from our own small CA (phoneCert.ts, kept in frontend/.cert). Install and trust the CA on the
 * phone once (/fort-mox-ca.crt) and the address just works. Merely accepting the warning instead works for a minute
 * or so on an iPhone, then requests start getting dropped.
 * VAULT_HTTPS_PORT picks another https port (falls back to 5174 if taken). VAULT_HTTP_PORT (off by default) adds an
 * http port that serves the PC itself and sends other devices on to https.
 */
function phonePorts(): Plugin {
  const httpsPort = Number(process.env.VAULT_HTTPS_PORT ?? 5174)
  const httpPort = Number(process.env.VAULT_HTTP_PORT ?? 0)
  return {
    name: 'fort-mox-phone-ports',
    apply: 'serve',
    configureServer(server) {
      const log = server.config.logger
      // hot reload's websocket arrives on these servers too; hand it to Vite's own server
      const forwardUpgrades = (s: http.Server) =>
        s.on('upgrade', (req, socket, head) => server.httpServer?.emit('upgrade', req, socket, head))
      const listen = (s: http.Server, port: number) => new Promise<number | null>((resolve) => {
        s.once('error', (e: NodeJS.ErrnoException) => {
          log.warn(`  Port ${port} not available (${e.code ?? e.message})`)
          resolve(null)
        })
        s.listen(port, '0.0.0.0', () => resolve(port))
      })
      const lanIps = () => Object.values(os.networkInterfaces()).flat()
        .filter((a) => a && a.family === 'IPv4' && !a.internal).map((a) => a!.address)
      const certs = phoneCert(path.resolve(import.meta.dirname, '.cert'), lanIps())
      // The CA's certificate (public part only), to install on the phone: open http://<PC's LAN IP>:5173/fort-mox-ca.crt
      // in Safari, then trust it (see the Live scanner page). After that the phone accepts the https address for good.
      server.middlewares.use('/fort-mox-ca.crt', (_req, res) => {
        res.setHeader('Content-Type', 'application/x-x509-ca-cert')
        res.setHeader('Content-Disposition', 'attachment; filename="fort-mox-ca.crt"')
        res.end(certs.caPem)
      })

      server.httpServer?.once('listening', async () => {
        try {
          const { pem } = certs // our own small CA + a certificate for this PC's addresses (see phoneCert.ts)
          const make = () => https.createServer({ key: pem, cert: pem }, server.middlewares)
          let secure = make()
          let port = httpsPort > 0 ? await listen(secure, httpsPort) : null
          if (port == null) {
            secure = make()
            port = await listen(secure, 5174)
          }
          if (port == null) return
          forwardUpgrades(secure)
          secure.on('error', (e) => log.warn(`Phone https server: ${e.message}`))
          const suffix = port === 443 ? '' : `:${port}`

          if (httpPort > 0) {
            const plain = http.createServer((req, res) => {
              const local = ['127.0.0.1', '::1', '::ffff:127.0.0.1'].includes(req.socket.remoteAddress ?? '')
              if (local) return server.middlewares(req, res)
              const host = (req.headers.host ?? '').replace(/:\d+$/, '')
              res.writeHead(302, { Location: `https://${host}${req.url === '/' ? '/scan/live' : req.url}` })
              res.end()
            })
            forwardUpgrades(plain)
            await listen(plain, httpPort)
          }
          const urls = lanIps().map((ip) => `https://${ip}${suffix}/scan/live`).join('  ') || `https://<PC's LAN IP>${suffix}/scan/live`
          log.info(`  ➜  Phone scanner (self-signed https, accept the warning once): ${urls}`)
        } catch (e) {
          log.warn(`Phone https server not started: ${e instanceof Error ? e.message : String(e)}`)
        }
      })
    },
  }
}
