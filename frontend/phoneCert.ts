import crypto from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import forge from 'node-forge'

/**
 * Certificates for the phone's https address, kept in frontend/.cert:
 *  - ca.pem / ca-key.pem: a small certificate authority of our own ("Fort Mox local CA"), made once. Install it on the
 *    phone and trust it, and the phone accepts this PC's https for good: no warning, and none of the dropped
 *    requests a merely "accepted" warning gives on iPhone.
 *  - server.pem: the https certificate (key + certificate), signed by that CA, for localhost and the PC's current
 *    LAN addresses. Made again when those change, or a month before it runs out.
 * Only ca.pem is ever served (the public part); the keys never leave the PC.
 */
export interface PhoneCert {
  /** key and certificate, PEM, for https.createServer */
  pem: string
  /** the CA certificate, PEM, to install on the phone */
  caPem: string
}

const DAY = 24 * 60 * 60 * 1000

export function phoneCert(dir: string, ips: string[]): PhoneCert {
  fs.mkdirSync(dir, { recursive: true })
  const ca = loadOrMakeCa(dir)
  const file = path.join(dir, 'server.pem')
  const wanted = ['127.0.0.1', ...ips].sort()
  if (fs.existsSync(file)) {
    const pem = fs.readFileSync(file, 'utf8')
    const cert = forge.pki.certificateFromPem(pem.slice(pem.indexOf('-----BEGIN CERTIFICATE-----')))
    const san = cert.getExtension('subjectAltName') as { altNames?: { ip?: string }[] } | null
    const has = (san?.altNames ?? []).map((a) => a.ip).filter((x): x is string => !!x).sort()
    const fresh = cert.validity.notAfter.getTime() - Date.now() > 30 * DAY
    const sameCa = cert.issuer.getField('CN')?.value === CA_NAME && ca.cert.verify(cert)
    if (fresh && sameCa && wanted.every((ip) => has.includes(ip))) return { pem, caPem: ca.pem }
  }
  const pem = makeServerCert(ca, wanted)
  fs.writeFileSync(file, pem)
  return { pem, caPem: ca.pem }
}

const CA_NAME = 'Fort Mox local CA'

interface Ca { cert: forge.pki.Certificate; key: forge.pki.PrivateKey; pem: string }

function loadOrMakeCa(dir: string): Ca {
  const certFile = path.join(dir, 'ca.pem'), keyFile = path.join(dir, 'ca-key.pem')
  if (fs.existsSync(certFile) && fs.existsSync(keyFile)) {
    const pem = fs.readFileSync(certFile, 'utf8')
    return { cert: forge.pki.certificateFromPem(pem), key: forge.pki.privateKeyFromPem(fs.readFileSync(keyFile, 'utf8')), pem }
  }
  const keys = rsaKeys()
  const cert = forge.pki.createCertificate()
  cert.publicKey = keys.publicKey
  cert.serialNumber = serial()
  cert.validity.notBefore = new Date(Date.now() - DAY)
  cert.validity.notAfter = new Date(Date.now() + 10 * 365 * DAY)
  const name = [{ name: 'commonName', value: CA_NAME }, { name: 'organizationName', value: 'Fort Mox' }]
  cert.setSubject(name)
  cert.setIssuer(name)
  cert.setExtensions([
    { name: 'basicConstraints', cA: true, critical: true },
    { name: 'keyUsage', keyCertSign: true, cRLSign: true, digitalSignature: true, critical: true },
    { name: 'subjectKeyIdentifier' },
  ])
  cert.sign(keys.privateKey, forge.md.sha256.create())
  const pem = forge.pki.certificateToPem(cert)
  fs.writeFileSync(keyFile, forge.pki.privateKeyToPem(keys.privateKey), { mode: 0o600 })
  fs.writeFileSync(certFile, pem)
  return { cert, key: keys.privateKey, pem }
}

function makeServerCert(ca: Ca, ips: string[]): string {
  const keys = rsaKeys()
  const cert = forge.pki.createCertificate()
  cert.publicKey = keys.publicKey
  cert.serialNumber = serial()
  cert.validity.notBefore = new Date(Date.now() - DAY)
  cert.validity.notAfter = new Date(Date.now() + 397 * DAY) // the most iPhones accept for a server certificate
  cert.setSubject([{ name: 'commonName', value: 'Fort Mox (this PC)' }])
  cert.setIssuer(ca.cert.subject.attributes)
  cert.setExtensions([
    { name: 'basicConstraints', cA: false },
    { name: 'keyUsage', digitalSignature: true, keyEncipherment: true, critical: true },
    { name: 'extKeyUsage', serverAuth: true },
    { name: 'subjectAltName', altNames: [{ type: 2, value: 'localhost' }, ...ips.map((ip) => ({ type: 7, ip }))] },
    { name: 'subjectKeyIdentifier' },
    { name: 'authorityKeyIdentifier', keyIdentifier: ca.cert.generateSubjectKeyIdentifier().getBytes() },
  ])
  cert.sign(ca.key as forge.pki.rsa.PrivateKey, forge.md.sha256.create())
  return forge.pki.privateKeyToPem(keys.privateKey) + forge.pki.certificateToPem(cert)
}

/** Node makes the key (fast); forge only signs. */
function rsaKeys() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 })
  return {
    publicKey: forge.pki.publicKeyFromPem(publicKey.export({ type: 'spki', format: 'pem' }).toString()),
    privateKey: forge.pki.privateKeyFromPem(privateKey.export({ type: 'pkcs1', format: 'pem' }).toString()),
  }
}

/** A positive random serial number, as hex. */
function serial() {
  return '01' + crypto.randomBytes(15).toString('hex')
}
