/**
 * Collects files from a drag and drop, walking into dropped folders (recursively), so you can drop a whole
 * folder like cardmarket-csv/src/main/resources. Plain file drops work too.
 */
export async function filesFromDrop(dt: DataTransfer): Promise<File[]> {
  const entries = [...dt.items]
    .map((item) => (item.kind === 'file' ? item.webkitGetAsEntry?.() : null))
    .filter((e): e is FileSystemEntry => !!e)
  if (entries.length === 0) return [...dt.files]

  const out: File[] = []
  const walk = async (entry: FileSystemEntry, path: string): Promise<void> => {
    if (entry.isFile) {
      const file = await new Promise<File>((resolve, reject) => (entry as FileSystemFileEntry).file(resolve, reject))
      // keep the folder path in the name so the import log shows where each file came from
      out.push(path ? new File([file], `${path}/${file.name}`, { type: file.type, lastModified: file.lastModified }) : file)
    } else if (entry.isDirectory) {
      const reader = (entry as FileSystemDirectoryEntry).createReader()
      // readEntries returns at most ~100 entries per call, so keep reading until it's empty
      for (;;) {
        const batch = await new Promise<FileSystemEntry[]>((resolve, reject) => reader.readEntries(resolve, reject))
        if (batch.length === 0) break
        for (const child of batch) await walk(child, path ? `${path}/${entry.name}` : entry.name)
      }
    }
  }
  for (const e of entries) await walk(e, '')
  return out.sort((a, b) => a.name.localeCompare(b.name))
}
