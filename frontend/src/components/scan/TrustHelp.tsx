/**
 * How to make the phone trust this PC's https for good. Only accepting the browser's warning works for about a
 * minute on an iPhone; after that requests get dropped until the page is reloaded.
 */
export default function TrustHelp() {
  const host = location.hostname
  if (host === 'localhost' || host === '127.0.0.1') return null
  const url = `http://${host}:5173/fort-mox-ca.crt`
  return (
    <details className="panel box live-trust">
      <summary>Certificate warning, or the scanner keeps losing the PC? Trust the PC once</summary>
      <ol className="small">
        <li>On the iPhone, open <strong>{url}</strong> in <strong>Safari</strong> (Chrome can't install it) and allow the download.</li>
        <li>Settings → <em>Profile Downloaded</em> (or General → VPN &amp; Device Management) → <em>Fort Mox local CA</em> → Install.</li>
        <li>Settings → General → About → Certificate Trust Settings → turn on <em>Fort Mox local CA</em>.</li>
        <li>Reload this page. No more warning, in Safari and Chrome.</li>
      </ol>
      <p className="small muted">Only this PC's own certificate authority is installed; its key never leaves the PC.
        If the PC gets a new address the page will still work: the certificate is renewed by itself.</p>
    </details>
  )
}
