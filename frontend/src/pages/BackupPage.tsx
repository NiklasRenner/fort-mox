import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../api/client'
import type { BackupVersion } from '../api/types'
import { ErrorBox, Loading } from '../components/Loading'
import { Badge, Button, PageHeader, Panel } from '../components/ui'

/** Backup & sync: your collection and orders go to a git repository you own, with every version kept. */
export default function BackupPage() {
  const qc = useQueryClient()
  const status = useQuery({ queryKey: ['backup', 'status'], queryFn: api.backupStatus, refetchInterval: 15_000 })
  const connected = !!status.data?.remoteUrl
  const history = useQuery({ queryKey: ['backup', 'history'], queryFn: api.backupHistory, enabled: connected })

  const refresh = () => qc.invalidateQueries({ queryKey: ['backup'] })
  const onError = () => refresh()
  const createKey = useMutation({ mutationFn: (replace: boolean) => api.backupCreateKey(replace), onSuccess: refresh })
  const connect = useMutation({ mutationFn: api.backupConnect, onSuccess: refresh, onError })
  const disconnect = useMutation({ mutationFn: api.backupDisconnect, onSuccess: refresh })
  const syncNow = useMutation({ mutationFn: api.backupSync, onSuccess: refresh, onError })
  const replace = useMutation({ mutationFn: api.backupReplace, onSuccess: refresh, onError })
  const restore = useMutation({
    mutationFn: api.backupRestore,
    onSuccess: () => qc.invalidateQueries(), // your whole collection changed
    onError,
  })

  if (status.isLoading) return <Loading what="Checking backup" />
  if (status.error) return <ErrorBox error={status.error} />
  const s = status.data!

  return (
    <div className="stack">
      <PageHeader title="Backup" subtitle={<>
        Keeps your collection and orders in a private GitHub repository. Fort Mox saves a new version whenever your data
        changes, and you can go back to any earlier version. Prices and card data aren't included, because Fort Mox
        downloads those again by itself.
      </>} />

      {!connected && (
        <Panel title="Set up">
          <ol className="steps">
            <li>
              <b>Create a private repository</b> on GitHub, e.g. <code>fort-mox-backup</code>.{' '}
              <a href="https://github.com/new" target="_blank" rel="noreferrer">New repository ↗</a>
            </li>
            <li>
              <b>Add this app's key</b> to that repository: <i>Settings → Deploy keys → Add deploy key</i>, paste the key,
              and tick <i>Allow write access</i>. The key only works for that one repository.
              {s.keyReady ? (
                <KeyBox publicKey={s.publicKey!} onReplace={() => createKey.mutate(true)} />
              ) : (
                <div><Button variant="primary" onClick={() => createKey.mutate(false)} disabled={createKey.isPending}>
                  {createKey.isPending ? 'Creating…' : 'Create key'}
                </Button></div>
              )}
            </li>
            <li>
              <b>Paste the repository's address</b> and connect.
              <ConnectForm disabled={!s.keyReady} pending={connect.isPending} onConnect={(url) => connect.mutate(url)} />
              {connect.error && <ErrorBox error={connect.error} />}
            </li>
          </ol>
        </Panel>
      )}

      {connected && (
        <Panel>
          <div className="sync-head">
            <div>
              <div className="muted small">Backing up to</div>
              <div className="mono">{s.remoteUrl}</div>
            </div>
            <div className="sync-state">
              {s.awaitingChoice ? <Badge tone="accent">Waiting for your choice</Badge>
                : s.running || syncNow.isPending ? <Badge>Syncing…</Badge>
                : s.lastError ? <Badge tone="down">Last sync failed</Badge>
                : s.changesPending ? <Badge>Changes not backed up yet</Badge>
                : <Badge tone="up">Up to date</Badge>}
              {s.lastSyncAt && <span className="muted small">Last backup {when(s.lastSyncAt)}</span>}
            </div>
          </div>
          {s.lastError && <p className="error-text small">{s.lastError}</p>}
          {syncNow.error && <ErrorBox error={syncNow.error} />}

          {s.awaitingChoice ? (
            <div className="choice">
              <p>
                <b>This repository already has a backup</b>, maybe from another PC. Pick which data to keep. The other
                version stays in the history either way.
              </p>
              <div className="toolbar">
                <Button variant="primary" disabled={restore.isPending || !history.data?.length}
                        onClick={() => history.data?.[0] && restore.mutate(history.data[0].id)}>
                  Use the backup{history.data?.[0] ? ` from ${when(history.data[0].time)}` : ''}
                </Button>
                <Button disabled={replace.isPending} onClick={() => replace.mutate()}>
                  Keep this PC's data
                </Button>
              </div>
              {(restore.error || replace.error) && <ErrorBox error={(restore.error ?? replace.error)!} />}
            </div>
          ) : (
            <div className="toolbar">
              <Button variant="primary" onClick={() => syncNow.mutate()} disabled={syncNow.isPending || s.running}>
                Back up now
              </Button>
              <span className="muted small">Otherwise it happens by itself within a minute of any change.</span>
              <span className="grow" />
              <Button variant="ghost" onClick={() => disconnect.mutate()}>Disconnect</Button>
            </div>
          )}
        </Panel>
      )}

      {connected && (
        <Panel title="Versions" actions={<span className="muted small">Newest first</span>}>
          {history.isLoading && <Loading what="Loading versions" />}
          {history.error && <ErrorBox error={history.error} />}
          {restore.isSuccess && <p className="ok-text">Restored. Your collection and orders now match that version.</p>}
          {history.data && history.data.length === 0 && <p className="empty">No versions yet.</p>}
          {history.data && history.data.length > 0 && (
            <ul className="versions">
              {history.data.map((v, i) => (
                <VersionRow key={v.id} version={v} latest={i === 0} busy={restore.isPending}
                            onRestore={() => restore.mutate(v.id)} />
              ))}
            </ul>
          )}
        </Panel>
      )}
    </div>
  )
}

function KeyBox({ publicKey, onReplace }: { publicKey: string; onReplace: () => void }) {
  const [copied, setCopied] = useState(false)
  return (
    <div className="keybox">
      <code>{publicKey}</code>
      <div className="toolbar">
        <Button size="sm" onClick={async () => {
          await navigator.clipboard.writeText(publicKey)
          setCopied(true)
          setTimeout(() => setCopied(false), 2000)
        }}>{copied ? 'Copied' : 'Copy key'}</Button>
        <Button size="sm" variant="ghost" onClick={onReplace} title="Makes a new key. The old one stops working.">New key</Button>
      </div>
    </div>
  )
}

function ConnectForm({ disabled, pending, onConnect }: { disabled: boolean; pending: boolean; onConnect: (url: string) => void }) {
  const [url, setUrl] = useState('')
  return (
    <form className="toolbar" onSubmit={(e) => { e.preventDefault(); if (url.trim()) onConnect(url.trim()) }}>
      <input className="grow" value={url} onChange={(e) => setUrl(e.target.value)} disabled={disabled}
             placeholder="https://github.com/you/fort-mox-backup" aria-label="Repository address" />
      <Button type="submit" variant="primary" disabled={disabled || pending || !url.trim()}>{pending ? 'Connecting…' : 'Connect'}</Button>
    </form>
  )
}

function VersionRow({ version, latest, busy, onRestore }: { version: BackupVersion; latest: boolean; busy: boolean; onRestore: () => void }) {
  const [confirm, setConfirm] = useState(false)
  return (
    <li>
      <div>
        <div>{version.message}</div>
        <div className="muted small">{when(version.time)} · <span className="mono">{version.id.slice(0, 7)}</span></div>
      </div>
      {latest ? <span className="muted small">Current</span> : confirm ? (
        <div className="toolbar">
          <span className="small">Replace your data with this version?</span>
          <Button size="sm" variant="primary" disabled={busy} onClick={() => { setConfirm(false); onRestore() }}>Restore</Button>
          <Button size="sm" variant="ghost" onClick={() => setConfirm(false)}>Cancel</Button>
        </div>
      ) : (
        <Button size="sm" disabled={busy} onClick={() => setConfirm(true)}>Restore…</Button>
      )}
    </li>
  )
}

function when(iso: string) {
  return new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}
