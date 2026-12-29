# poctos specification

poctos is an admin browser for Talos Linux clusters on a phone, read-only but for two writes behind a write window. It
is the sibling of pock8s and inherits its security model, its design language and its engineering rules. What poctos
takes over from there is written down here. This document describes the app as built and the decisions behind it.
`docs/ROADMAP.md` says what came in which version up to 1.0, and what may come after it.

## Summary and decision log

| Decision | Why |
| --- | --- |
| Read-only by default, two writes behind a window | A phone is easy to lose. Until 0.6 poctos had no write call of the Talos API at all; since 0.6 it has reboot and shutdown of one machine, each only inside a write window that a fresh authentication opens, with a confirmation and a log. See "Writes" |
| Recommend `os:reader`, warn for more, never block | Reading needs nothing more. Blocking an admin talosconfig would only push users to copy the key elsewhere; a visible warning and the `talosctl config new --roles os:reader` command lead them to the safer key |
| The CA comes from the talosconfig and is the only trust anchor | Talos clusters have their own CA. Trust-on-first-use or system CAs would add a weaker path for no gain |
| The private key stays PEM, sealed in the vault | Talos up to 1.14 issues Ed25519 client keys; the Keystore cannot hold them before API 33 and talos-kmp cannot sign with a Keystore Ed25519 key. Clusters made with Talos 1.15 get ECDSA P-384 keys, stored the same way. See `decisions/0001-talos-client-key-storage.md` |
| Pull, not watch | apid answers single requests. Screens ask when they open, on refresh, every 30 s if the user wants, and after an unlock or a granted permission |
| One call per part of a screen | With `os:reader` some calls may be refused while others work; a refused etcd call must not blank the services |
| Gateway on the JVM target | talos-kmp's TLS uses Bouncy Castle JSSE on the JVM; Android consumes the JVM target, like pock8s's `data-kube` |
| Same modules, same rules as pock8s | Two apps, one way of working: who knows one, as a user or in the code, knows the other |
| Writes come in 0.6, and only two: reboot, shutdown | Every cluster counts as production and the window lasts 10 minutes. The upgrade waits for after 1.0: done wrong it can cost the cluster, so it needs more experience with writes first. See "Writes" and `docs/ROADMAP.md` |
| One write window per cluster; reboot and shutdown each confirmed by the typed full hostname; no force, staged upgrade or power cycle | Opening one cluster says nothing about another; a typed name cannot be given by accident. Force, the staged upgrade and the power cycle wait for after 1.0. See "Writes" |
| Sibling look: shared structure, own petrol accent and squared forms | The apps read as one developer's through the mark, type, status vocabulary and structure; petrol and squared slabs mark poctos as the other app. See "Look: the sibling contract" |
| Removing a cluster is behind Manage on Home, as in pock8s | poctos follows pock8s, which has no Remove on Home's rows. Both apps reach removal through **Manage** in Home's title. See "Routes" |
| Tablet layouts as in pock8s: a table for lists, a detail in two columns | A stretched phone layout is a defect in both apps. See "Member list", "Machine screen" and "Look: the sibling contract" |
| "Every 30 s" pauses only on what asking again repeats | A node that reboots comes back, so failures of the connection keep the polling; every endpoint refused for TLS 1.3, or the client certificate refused, pause it. See "Refresh" |
| Certificate warnings for the talosconfig's client certificate and CA only | `os:reader` may not read the machines' certificates. See "Member list" |
| Mounts are the mount statuses | As `talosctl get mountstatus`, what talos-kmp's `mounts()` reads. See "Machine areas" |
| A machine's disks, mounts and network each on a route of its own | A node lists a link and addresses per pod and a mount per volume; inline they would make the phone's machine screen endless, and on their own they are asked only when opened. See "Machine areas" |
| The member list's sort is kept across a restart; an empty list or pane says why it is empty | The order a user chose is still the one they want tomorrow, and a blank pane looks like a fault. The sort is stored per cluster in the encrypted database; the empty states are one shared component in both apps. See "Member list" and "Empty states" |
| QR import: one plain-text code, an admin key as from a file | One Ed25519 read-only context fits one code; more is a file. Refusing an admin key at the scan protects nothing, the key was on a screen already, and the guide says to put only a read-only key in a code. See "QR import" |
| A demo cluster in every build, made up inside the app | Whoever has no cluster at hand can see what poctos does. It is added on request, marked by words, needs no network, and its writes keep every step of a real one. See "The demo cluster" and `decisions/0004-demo-cluster.md` |
| Cluster health from the answers poctos already reads | `talosctl health` runs checks that need more than `os:reader`. See "Member list" |

## Product scope

### Principles

- Read-only unless a write window is open, every protection on without a setting, nothing hidden: a node or a call that fails
  shows its failure in its place.
- Status is never colour alone: the six `HealthState`s of pock8s, each with its own glyph.
- Tablets are first class: compact, medium and expanded layouts from the window size class.
- Text from a machine (hostnames, service messages, conditions, etcd alarms) is untrusted and drawn through
  `UntrustedText`.

### Milestone 1

In: talosconfig import from file or clipboard, contexts, review with role advice; app lock and vault as in pock8s;
Home with the clusters, member list, machine screen; refresh; dock, rail and breadcrumb; light and dark; debug demo
clusters. Released as 0.1.0: a signed APK on GitHub Releases (`docs/RELEASING.md`). 0.1.1 adds what was done since: the tablet layouts, Home's Manage mode, the lock that cancels
the requests in flight, the narrower keep rules, the licence texts in the APK, and TLS 1.3 alone through talos-kmp
v0.2.0. 0.2.0 adds, early, the logs of 0.3, the reading of 0.4, the reboot and shutdown of 0.6 and the licence
screen of 1.0, built against talos-kmp v0.3.1. 0.3.0 adds the empty states and the member list's sort kept across a
restart, the lock on return after the device slept and the confirmations only the compiler lets the sheet make, on
the same talos-kmp v0.3.1. 0.5.0 adds the bridges of 0.5: the QR import, "Open in pock8s", and Omni and proxy
endpoints, with the clipboard's clear on return and at screen-off, built against talos-kmp v0.4.0. There was no
0.4.0. 0.5.1 adds no feature: it fixes the unlock prompt that could come before the clipboard's clear, the scanner's late
release of the camera and the log's copy notice, and asks the keyboard not to learn two fields, built against talos-kmp
v0.4.1. 0.6.0 adds, from 1.0, the About page, the hardware keyboard and the pointer, and the fixes of the import and
the lock, with the scanner's second pass and the role advice for newer Talos roles, built against talos-kmp
v0.4.2.

Not in milestone 1: logs and dmesg, any write (reboot, shutdown, reset, apply config), Kubernetes integration, QR
import, store listings, iOS, desktop and web apps.

## UX and navigation

### Routes

The drill stack of pock8s (`DrillStack`, saved as JSON in the shell's `SavedStateHandle`) with these routes:

| Route | Screen |
| --- | --- |
| `Home` | The clusters: name, role advice, endpoints, certificate expiry; remove behind **Manage**, with a confirmation |
| `AddCluster` | The import: source, contexts, review |
| `Members(cluster)` | The machines of a cluster |
| `Machine(cluster, node, hostname, controlPlane)` | One machine |
| `Logs(cluster, node, hostname, controlPlane, service)` | A service's log of one machine, or its kernel log when `service` is absent (since 0.3) |
| `Area(cluster, node, hostname, controlPlane, area)` | The disks, mounts or network of one machine (since 0.4) |
| `Settings` | The app's own settings: the size of rows and keys |
| `About` | What poctos is, its version, the library, who makes it, the links and the way to `Licences` |
| `Licences` | The licences of everything in the app: fonts, glyph sets, libraries, the Talos protocol definitions |
| `LicenceText(entry)` | The full texts of one entry, by its id in the index |

**Settings** and **About** are text actions at the foot of Home, side by side where they fit, with clusters and without
(pock8s's About is in its Settings). **Settings** drills to `Settings`, see "The app's settings". **About** drills to
`About`; the screen and its links are under "About and its links". Back, Esc and the arrow leave it.

**Licences** is the last row of About. It drills to `Licences`, a list by group (This app, Fonts, Glyph sets in the monospace
font, Libraries, Protocol definitions; an empty group is not drawn), each row with the name, what it is and its licence
in that order, so a screen reader names the part before its licence. A row drills to `LicenceText`, which shows the
licence and the note, then the texts of the entry whole, one under the other, each under its file name as a heading. On
expanded windows the text sits beside the list, as a machine beside its member list (`PaneLayout`), the row of the open
text is marked, and another row replaces the text; on compact and medium windows the two are shown one at a time. Back,
Esc and the arrow all pop the stack, the list keeps its scroll position when a text closes, and a text opens at its
top. The texts are the files of `assets/licenses/` and nothing else is read: no network, and a name that is not a
plain file name is refused. If the index cannot be read the screen says "The licences could not be read from the app.
Reinstalling poctos restores it." with **Retry**.

`assets/licenses/index.json` (`app-android/licenses/index.json`) lists the entries, the same format as in pock8s:
`{version, entries: [{id, group, name, licence, note, texts, modules}]}`. `verifyLicenceIndex`, part of `check` and a
dependency of `releaseApk`, fails unless every module of the release runtime classpath (by the group and name of the
module, the root build's own projects left out) is covered by an entry, every pattern still matches, every text exists
and is named, every library entry covers a module, Bouncy Castle, Wire, talos-kmp and the Talos protocol definitions
(MPL-2.0) are in it, and the NOTICE copies equal their originals (`poctos-NOTICE.txt` the root `NOTICE`,
`talos-kmp-NOTICE.txt` the one in talos-kmp's jars). `Apache-2.0.txt` is the repository's `LICENSE`. Paragraphs are set to the screen's
width, tables and rules keep their lines; the words and their order are the file's.

Opening a machine from the list drills; opening another one while a machine is on top replaces it, so Back always
returns to the list. A log or an area drills from its machine the same way, and another log or area of that machine
replaces it, so Back returns to the machine; both are a `MachineChild`, shown beside their machine on medium and
expanded windows, with the machine's node in the chrome. A route never carries a line of a log. A single imported cluster opens its members; several go to Home.

One screen offers one way to add a cluster, always in the words **Add cluster** (`ShellState.offersAdd`). It is in the
dock, in the place of the cluster chip while no cluster is open: at the bottom, where the thumb is, whole at every font
size and at hand on a Home with many clusters, too. On wide windows it is at the foot of the rail, on every screen. A Home
without clusters has one button for it under the words that explain it, so the dock and the rail offer none there, nor while
the import is open. Only those words scroll, the button stays above the dock. A short window (`LocalShortWindow`) has no room
for that: there the dock or the rail has Add cluster and Home has no button. So an empty Home opens with Add cluster in view
at every font size, also when it says that the cluster list was lost. Back from the import returns the focus to it.

Home's rows carry no Remove, as in pock8s: **Manage** in the title turns Home into its Manage mode, where every row shows **Remove** and opens nothing, and the action reads
**Done**. Done, Back and Esc leave the mode; Back and Esc first close an open removal question. Removing asks first,
as before, and the mode stays on for the next cluster until the last one is gone, however it went (a vault reset
too). Opening a cluster, adding one or the Home button end the mode. It is saved with the drill stack, so rotation and
process death keep it, and the list keeps its scroll position across the switch. Manage and Done take the same width,
so nothing in the title moves under a second tap. While managing, the action has the mode as its state description,
so a tap on Manage or Done is said by the action alone. A switch from elsewhere (Back, Esc, the last removal) is said
once by a polite live region outside the list, also when the title has scrolled away; its text goes again after a
second, so it leaves no silent stop for a screen reader's swipe. With a keyboard, when the Remove that has the focus
goes away (the mode ends, or its cluster is removed, also through the question it opened), the focus goes to Manage,
or to the import when no cluster is left. When the focus is anywhere else, on the rail for one, it stays there.
pock8s's Manage opens a page of its own, the cluster list, from which a cluster's settings remove it; poctos has no
cluster settings, so its Manage is a mode of Home with the same entry and the same confirmation.

### Import

1. **Source.** "Open file" (the system document picker, read-only, at most 256 KiB, strict UTF-8; "Picked files"
   below), "Paste from clipboard" (the clipboard is cleared right after reading it) or "Scan a QR code" ("QR import").
   One picker or scanner at a time: a second tap while one is open starts nothing (`SingleFlight`). The screen
   recommends a read-only certificate and shows `talosctl config new poctos-talosconfig --roles os:reader`, to be run on a
   computer. The command is drawn on two lines joined by a backslash, as a shell takes it: it is read from the phone and typed, and a
   phone's width broke it between "--" and "roles".
2. **Contexts.** One row per context with its role advice, endpoints and issues. The current context is preselected
   when it can be imported, else the only importable one. A context with a blocking issue says why and cannot be
   chosen. The row is one checkbox for a screen reader, which hears "Ticked" or "Not ticked": of a
   box that is not ticked TalkBack says nothing by itself.
3. **Review.** Per chosen context: first the full SHA-256 fingerprint of the CA, then role advice, roles, endpoints
   (under one written as a URL, the address dialled), nodes (or "the endpoint answers"), certificate subject, expiry and key
   type, and the non-blocking issues. Endpoints, nodes and the address dialled are drawn whole at every size, through
   `WholeUntrustedText` (no line limit, no ellipsis, up to 1,024 characters, so a host of 253 characters written as a
   URL with a port fits): the user checks them before trusting the key. The user compares the fingerprint if they know
   it, then imports. Each step starts at its top. In a short window ("Context chrome and layout") the sentence that asks for
   the comparison comes after the cards, so the name and the fingerprint of the first one come right below the title; how
   much of the fingerprint is in sight there depends on the window and the font size.

Issues found by the reader (`ImportIssue`):

| Blocks the import | Warns only |
| --- | --- |
| no endpoints, an endpoint that is not a host or an entry of `nodes` that names no machine or several (`NodeName`), named with what to write instead, no CA or an unreadable CA, no certificate or an unreadable one, no key, an unsupported or encrypted key, a key that does not belong to the certificate, a certificate not issued by the context's CA, a role whose name has a line break or a null character; alone and instead of all these, a sign-in through Omni or another sign-in than the client certificate (see "Omni and proxy endpoints") | expired, not yet valid, a cluster with this name and CA already imported |

Role advice (`RoleAdvice`), from the certificate's subject organizations:

| Advice | Roles | Shown |
| --- | --- | --- |
| Read-only | `os:reader`, alone or with `os:image:verifier` or `os:content-library:reader`, which add nothing to it | Recommended, lock glyph |
| More than read | `os:operator`, `os:etcd:backup`, `os:meta:writer`, `os:content-library:writer` | Warning box: the key could change machines; poctos's own writes are named only for a role that may make them |
| Unknown role | any organization poctos does not know beside `os:reader`, or an unknown one that starts with `os:` | Warning box: poctos does not know the role and cannot say what it may do |
| Admin | `os:admin`, `os:impersonator` | Warning box: the key could reset or wipe the cluster; still importable |
| No role | none of the above | Failed box: every call will be refused |

The first that fits decides, in this order: admin, more than read, unknown, read-only, no role. The roles are those of Talos
1.12 to 1.14 and v1.15.0-rc.0 (`pkg/machinery/role/role.go`): `os:image:verifier` and `os:meta:writer` came with 1.13,
the two of the content library with 1.15. Until 0.5.1 poctos knew only the five of 1.12 and called a certificate with
`os:reader` and any role it did not know read-only. The advice is words only: what a write is checked against
(`TalosRoles.allows`) stays `os:operator` and `os:admin`, and an unknown role never allows one.

Talos trims each organization (Go's `strings.TrimSpace`) and then compares it exactly, so `" os:admin"` is admin to it.
The advice reads a name the same way (`TalosRole.asTalosReads`). The write check does not: a role with blanks
around it warns and never opens poctos's own writes, and the review says so. poctos reads the organizations as they
stand in the certificate, without the escaping of a printed name and one attribute at a time, as Go does: a common
name in the same part of the subject is no role. A text is read by the rules of Go's `crypto/x509` (`SubjectNames`):
an organization of a string type Go does not keep is not there, and a text its type does not allow, invalid UTF-8
above all, makes the certificate unreadable. poctos keeps the blanks in the database, so the difference survives a
restart.

Reading needs `os:reader`, `os:operator` or `os:admin` (`machined.go`). A certificate that only writes, or only
impersonates, gets a second sentence in its warning: Talos will refuse what poctos reads, too.

An organization is free text from the certificate, so its name is cleaned as untrusted text wherever it is shown, also
inside the sentences that warn about it (`roleNamesText`):

- Talos's roles come first and are never left out; then names that start with `os:`, then the rest, at most eight of these
  two kinds, and "and N more".
- A name with a comma, a blank inside or another sign of the sentence stands in quotes, so it never reads as two.
- A blank that cannot be seen (at an end, doubled, U+00A0, U+2800, a variation selector, a control outside the first
  plane) shows as its code point, and a run of them as one mark with their number, "‹U+0020 ×70›".
- A name is cut at 64 characters as shown, its marks included; a role of Talos with blanks around it never is. Names that
  look alike after that are numbered, "(2)". So the whole text stays under 1,300 characters.

**What cannot be read never ends the app.** Bouncy Castle parses much of a certificate only when asked for it, and
throws then. So the import asks a certificate or a CA everything at once, at one guarded place
(`Certificates.certificate`), and works on the answers (`ReadCertificate`); the key and the signature checks go
through the same guard. What throws there is a certificate, a CA or a key that cannot be read, with that reason.
`BrokenCertificatesTest` changes every byte of each.

A name with a line break or a null character is refused at the import: the database keeps one name per line.

The talosconfig text and the preview with its keys live only in the import ViewModel's memory, never in a
`SavedStateHandle`. The ViewModel forgets them when the app locks or the import leaves the stack.

**An import cut short by a lock** says so on the first step after the unlock, with the names of the contexts that
are stored and of those that are not (`ImportCut`). It holds names only, in memory only: the end of the process takes it
away, and so do the next source, the next lock after it could be read, and leaving the import. Leaving while the import
runs is the user's own end and shows nothing. The lock screen shows nothing of it.

**Picked files.** The same rules as pock8s's add flow and its `DocumentReader`, so both
apps read a picked credential one way. The picker is another app; while it is in front poctos is in the background and
locks after 60 s, or at once when the screen goes off. Only the picked document's address waits across a lock
(`TalosconfigSources`, app-scoped, so a rotation keeps the wait):

- The document is opened only once the app is unlocked (`AppLock`'s state, so the prompt is no unlock), once, through
  the content resolver, read-only, into memory: no persisted URI permission, no copy, no cache file, no log line. A
  file picked behind the lock is read after the unlock; until 0.5 it was dropped and picked again.
- A lock while the provider delivers ends the read at once, and so does the import leaving the stack (its pick is
  cancelled, `SingleFlight.cancel`) and a provider that has not delivered within 30 s; the stream is closed, which ends
  a read blocked on it. The bytes are handed over only if the app is still unlocked when the read ended; otherwise they
  are zeroed and the pick gives `Dropped`, which says nothing to the locked app.
- Every way out but the handover zeroes what was read, a close of the stream that fails after the read included (the
  read closes the stream itself, without `use`, which would carry the array away unzeroed with the close's failure); the
  buffers the read grew out of are zeroed as it goes, the returned array is zeroed once decoded, and so are the
  decoder's characters. The decoded String cannot be zeroed.
- The read runs on `Dispatchers.IO`, as pock8s's does, in a scope the caller does not wait for, under a supervisor of
  its own: a job in the context it is given is dropped (`context.minusKey(Job)`), so one failed read never stops the
  next. A provider that hangs in opening holds its IO thread until it answers, and the read's slot with it: the timeout
  frees the import, not the slot. At most two reads run at once in the whole app: the import is the reader's only caller
  (`TalosconfigSources`, app-scoped, the one `DocumentReader` of the graph), so hanging providers cannot pin more of the
  threads the app shares; a pick beyond them is not opened and says so ("Two files opened earlier have not arrived yet,
  and poctos reads no more until they do. Paste the talosconfig, or close poctos completely (swipe poctos away from the
  recent apps) and open it again.", without a name), and the slots stay held until those providers answer or the process
  ends. Back or Home ends no process: Android keeps it cached. poctos starts no service (the one CameraX declares is
  disabled), so nothing holds the process in the foreground, and removing its task from the recent apps ends it on
  Android as Google ships it (a device maker's Android may differ; not confirmed on a phone). No thread pool of
  its own: the domain's `WriteGateArchitectureTest` refuses a `Thread` in main code and allows of `java.util.concurrent`
  only the scanner's `Executors` and `ExecutorService`, not the `ThreadPoolExecutor` a refusing cap would need. A
  provider that throws (a `RuntimeException` across Binder) gives an unreadable file: it is caught in the read, where it
  would otherwise escape into the reader's scope and end the app.
- The decoding takes the bytes over and zeroes them whatever it gives, and decodes into a character buffer of its own,
  made only after the size check, that it zeroes too, also when a malformed byte stops it after the key.
- What the sources hand back reaches the import's state only inside `WhileUnlocked`, a second gate.
- From the unlock to the end of the read the screen shows "Reading the talosconfig" and the sources wait. A read that
  did not arrive in 30 s says so beside **Open file** ("The file did not arrive within 30 seconds…"), and so does one a
  lock cut off, after the unlock ("poctos locked while the file was read…"), and one behind two hanging reads; none
  names the file.

### QR import

The same design as pock8s's scanner.

- **What a code holds.** One QR code with the talosconfig as plain text, as `qrencode -t ansiutf8 -r
  poctos-talosconfig` shows it. A code holds at most 2,953 bytes; one Ed25519 context with an `os:reader`
  certificate is 1.6 to 1.9 KB, version 29 to 32 at level L; one of a cluster made with Talos 1.15, ECDSA on P-384, is
  2.3 KB, version 36. Several contexts or an RSA key do not fit and stay
  file-only. No gzip, no series of codes: a code of a series (QR structured append) is refused as too large, text
  that no single code of a talosconfig could be (more than 2,953 bytes, only digits or capitals fit that) and text
  that breaks the rules of a paste (`talosconfigFromText`: control characters but tab, CR and LF) as no talosconfig,
  and so is text the reader cannot read. Neither reason quotes what was scanned; for a scan the reader's message,
  which may quote the text, is not shown.
- **Same path as a file.** The scanned text goes through the same reader, contexts, role advice, Omni refusal and
  review as a file or a paste. An `os:operator` or `os:admin` key is imported after the same warning. The
  contexts step starts with "Scanned. Close the QR code now." after a scan, and only then.
- **Camera permission.** `CAMERA`, a runtime permission, asked over the import screen when the user taps "Scan a QR
  code" and at no other time. The manifest declares `android.hardware.camera`, its autofocus and `camera.any` as not
  required. A first refusal says so and the source asks again next time; after the second, when Android no longer
  asks, the notice offers "Open settings" (the app's page in the system settings), as the local network access does.
  "Refused before" is a flag in private, non-backed-up preferences. A device without a camera gets its own notice.
- **The scanner.** `QrScanActivity`, not exported, with `FLAG_SECURE` set by the scanner itself before anything is
  drawn, besides `SecureWindowPolicy`; the flag also blanks its preview in the recents. Its manifest's
  `excludeFromRecents` and empty task affinity change nothing in the main activity's task, where it runs (they act
  only on a task's root); they stay as pock8s has them. It opens only while the import waits for it and the app is
  unlocked (`QrScanHost.scanWanted`, which the application hands it), and ends when that turns false: a scanner over a
  lock, or one Android restores after process death, ends before the camera starts. CameraX `Preview` and
  `ImageAnalysis` (keep only the latest frame) at 1920x1080 in 16:9, else the closest larger, else the closest smaller
  size: CameraX's default 640x480 leaves about 2.3 pixels a module for a version 32 code at 70 % of the short side,
  too few (`QrDecodeTest`). ZXing decodes the Y plane on the device, QR only, `TRY_HARDER`, UTF-8. Each frame is
  copied once without its row padding. A frame that gives nothing is read a second time: its centre square, enlarged
  to twice the size (not above 1440 pixels, where the pixels suffice, and not once the scan ended). Both pictures and
  ZXing's binarised ones are zeroed after every decode, an exception's included, and so are the byte copies ZXing
  hands back with a result (its raw codewords and byte segments); the size check counts the text's UTF-8 bytes without
  encoding it. The analysis thread has one frame at a time and CameraX keeps only the latest for it, so a slow phone
  skips frames and queues none; the camera's release does not wait for the frame in work. ZXing keeps copies this
  cannot reach until the garbage collector takes
  them: the sampled grid of the code's modules, the codeword arrays and the `StringBuilder` of the text; the decoded
  String cannot be overwritten. No `ImageCapture`, `VideoCapture`, media store, file, bitmap or log
  (`ScannerArchitectureTest`, as strict as pock8s's: also no clip data, clipboard, network, toast, notification, and
  no exception, `check`, `require`, `error` or `TODO` that carries a value, in calls over several lines too, and a
  line that starts with `*` (a spread argument) is scanned as code; no intent type, component, package, selector,
  category or chooser, no `ComponentName`, no `android.system.Os`, intent parsed from text, SQLite, process, event
  log, lines written to a path, cancellation with a cause, constructor reference to an exception, exception message by
  override or stack trace built by hand; no class, method or field looked up by its name (`Class.forName`,
  `loadClass`, `getMethod`, `getField` and their declared forms) or through a class's lists of them, or a constructor
  by reflection; a call word counts with any whitespace before its parenthesis, a line break included; no import under
  another name, no backtick, no block comment that does not start its line, no TLS socket, no anonymous subclass of an
  exception, no override of an exception's message with any modifiers, no override of `toString` but the two that say
  a size, no system or method trace, heap dump, `MethodHandles`, web view, download manager, task description,
  shortcut, screen-reader announcement, platform HTTP stack, provider insert or update, message object, thread or
  coroutine name; and no raw string, which the scan's comment stripper cannot read, so it refuses them outright, as
  pock8s's does; the paste lives in `app/clipboard` for that). It matches words, not meaning. Examples of what it
  leaves to review, not a complete list: an exception class of the code's own, an alias of a forbidden name by
  `typealias`, a lazy message held in a value, a member reference such as `Class::forName` and Kotlin's own
  reflection. The scanner ends in `onStop` unless the configuration changes, and in `onPause` while the screen is off:
  leaving the app or turning the screen off ends the scan, so it never stays over an app that locks. It releases the
  camera the moment it ends, by whichever way (`releaseCamera`, the provider's unbind), not at the stop CameraX waits
  for: Android pauses an activity at the power key at once but may stop a finishing one seconds later while the display
  sleeps. The tests hand the scanner a camera of their own (`QrScanActivity.cameraProvider`, a `ScanCamera`, which
  `ProcessCameraProvider` stands behind in the app) and see the one unbind after the bind; a provider that fails after
  the scan ended keeps that end's result. **Close** below the picture cancels as Back does. After 15 seconds without a code
  the line at the top changes to "Not read yet. Make the code larger on the screen, or go back and open the file.", which a
  screen reader says once; after a turn the 15 seconds begin again.
- **Behind the lock.** The first decoded result goes to the app-scoped `TalosconfigSources` in memory, never into the
  result intent, and is handed on once. It is kept only when it arrives while a scan waits and the app is unlocked
  (`deliverScan`, on the main thread, where the lock flips), and handed on only if the app is still unlocked when the
  scanner's result comes back; a lock ends the wait at once and forgets the scan. What comes back reaches the import
  only inside `WhileUnlocked`, and the import's read runs there too. A permission answer after a lock opens no camera,
  and a code decoded in the instant of a lock is dropped. The same design as pock8s's `AndroidKubeconfigPickers`.
- **The camera's question.** A device without a camera is told so before anything is asked. A question whose caller
  is gone leaves no wait behind. The flag "refused before" is forgotten once the camera is allowed, so after a revoke
  or an expired one-time grant a closed dialog is not read as "Android no longer asks". "Open settings" opens the app's
  own details page and nothing else (`AppSettingsPageTest`).
- **Known limit.** How large a code is read depends on how its modules fall on the camera's pixels, so it is read at
  some distances and not at others. `QrDecodeTest` counts it on drawn frames of 1920x1080: two payloads a size, each
  at ten distances filling 60 to 96 % of the short side, first with the first pass alone, then with the second.

  | Code | Straight: first pass, with the second | Tilted 4 degrees, with noise |
  |---|---|---|
  | Version 29 (1,611 bytes) | 16, 20 of 20 | 6, 17 of 20 |
  | Version 32 (1,900 bytes) | 12, 18 of 20 | 2, 9 of 20 |
  | Version 36 (2,341 bytes, a context of Talos 1.15) | 5, 14 of 20 | 0, 5 of 20 |
  | Version 40 (2,953 bytes, the largest) | 10, 11 of 20 | 0, 4 of 20 |

  With twice the tilt and more noise neither pass reads any. On the development laptop the second pass takes a frame
  from about 4 to 13 ms, and from 12 to 34 ms with noise. So the hint and the guide say to fill the picture and to
  move slowly closer, which passes through many distances. A phone's camera read
  the code of an `os:reader` talosconfig on 15 December 2026; the code's version and the seconds it took
  were not noted. On 16 December 2026 0.6.0 read the code of a cluster made with Talos 1.15 on a current flagship with
  Android 17. Should a phone fail on a version 30 to 36 code, a compressed code (gzip) is the next thing to try.

### Member list

The members come from discovery, which every node has, control plane first, then by hostname. poctos asks the first node of the
talosconfig, or the endpoint itself when it names none. Each row shows hostname, role, address and OS version, and that machine's
own status, asked of every machine at once: an answer, "Asking" with a spinner, or the node's failure. The open
machine is marked on wide windows.

From a minute on the members, a machine and an area say under the title how old their answers are, "Answers from 12 min ago"
(`answersAge`), muted and on the clock that counts deep sleep: without "Every 30 s" a list left open on a tablet says "Ready" for hours. Of the members
it is the age of the oldest answer shown without a mark of its own: during a refresh the old age stays until every machine, and etcd,
has answered or failed, since a row shows its last status until then. A refresh that failed, or that the lock or the next one cut off,
keeps it too. A machine and an area replace all their parts at once, so one part that answered renews theirs; where nothing answered
there is no age. Nothing below moves for it: it fits under the title
beside the actions, and where it does not, on a narrow phone or with large text, its line is kept free. It is no live region.

A failure of the connection is worded for its place. In a row, beside the hostname, it is short, "Cannot be reached or verified"
or "No answer in time" (`failureShort`). Where it stands for a screen, an area or a log it also says what to do, as does a refused
certificate (`failureAdvice`): "Check the machine, and this phone's Wi-Fi or VPN." Inside another sentence, and beside parts that the
same machine answered, it is the sentence alone (`failureText`).

Where the list has the room it is a table, as pock8s's resource list: columns Status, Hostname, Role and
Addresses, and Version from 840 dp; the table needs 520 dp. Both widths are those of the list itself, not of the
window, and grow with the font size. A pane stands beside the list on medium and expanded windows even
before a machine is open (see "Context chrome and layout"), so a medium window shows the rows, the list having 45 % of
it; an expanded window shows the table beside that pane, about 700 dp on a 1280 dp tablet, without Version, and the
rows beside a machine, where the list has about 450 dp. The status column
shows the glyph and the word or reason, wrapping in its cell; a node's failure folds to two lines with **Show all**,
as in a row, but the short words for one of the connection stand whole at any font size. The table's rows are at least 48 dp high and grow with their content.

**Who is asked for the list** (`LoadMembers`). The first node may be the very machine that is down, so the others are asked after
it, in the talosconfig's order, and at last the endpoint itself, which answers when every node named is gone. The next one is asked
as soon as the one before is out of reach, or after 3 seconds without a word: a call to a machine that is off ends only after
10 seconds, and each refresh would wait for it. The earlier one is still waited for, and whoever answers first gives the list. A
first node that answers within the 3 seconds is the only one asked, so nothing gets slower. At most five nodes are asked, and
after 20 seconds, less than the 30 of "Every 30 s", nobody is waited for. Only a refusal ends it (`endsTheSearch`): a role or a client certificate that one node refuses is refused by
all, and an endpoint that does not prove to be this cluster's (a certificate without its name, no TLS 1.3) is never followed by
another try; nor is anything asked again that the vault or Android refused. Any other failure, an internal error or an answer that
cannot be read, is that node's own and the next one is asked, within the same bounds. So is an empty list: a node that just booted knows
nobody yet, and "No machines found" shows only when every node asked answered, each with an empty list. If any failed or said
nothing, that failure is shown and the machines from before stay, or an outage would read as a cluster without machines. When no
node lists any, the screen shows what a node said of itself if one did, else the plain failure beside an empty list, else the failure
names who was asked: "poctos asked 10.20.0.11 and the cluster's endpoint for the list of machines. None of them answered.", then the
first one's failure (`NoNodeAnswered`).

**A machine no call can name** (`TalosFailure.UnaskableNode`). Names come from discovery and from the talosconfig, and can be anything. A
call carries a name only when it is printable ASCII without a space or a comma (`NodeName`, talos-kmp's rule, which a test of the
gateway holds it to); the library throws on any other, which would end the app. So the gateway asks the rule before every call and
every log, and the write channel before it builds a writer. It does not catch `IllegalArgumentException`, so a fault of our own stays
visible; only a log's blank id, which a node may list, is caught where the log is asked for. A machine is asked by its first address that can be named, else by its hostname. One without either keeps its row, unknown,
"This machine has no name poctos can ask."; its screen says why, without Retry, logs or writes, and "Every 30 s" pauses there. An empty
hostname reads "(no hostname)". Entries of `nodes` that cannot be named are passed over in the search above; a notice above the
rows names them, and the endpoints that are left out (`LoadUnusableEntries`), since only a cluster from before the import refused them has any.

The list can be sorted by any column: a tap on a header sorts by it ascending, a second tap turns it around. Above the
rows a **Sort** action, its direction as a chevron after the label, offers a sheet with the same columns, where the
chosen one says its direction and that choosing it again turns it around; the sheet stays when a resize shows the
table, which sorts by the same columns. The action is not among the title's actions, which do not wrap and would
leave a phone's title no room at a large font size. The default is the role, ascending, which is the order above; ties keep it. Status ascending puts the
machines that need attention first (failed, warning, progressing, unknown, suspended, ready) and those still asked
last. Numbers in hostnames, addresses and versions sort by their value. The sort is kept in the list's
`SavedStateHandle`, so rotation, resizing and process death keep it, and it is stored per cluster in the
encrypted database (table `list_sort`, see "Persistence"), so a restart keeps it too. The saved state wins over the
stored sort, and a sort chosen before the stored one has been read wins over it. A stored sort that is missing,
unreadable or names a column the list no longer has gives the default; a store that fails to save loses the sort of
the next restart, nothing else. Only the cluster's id, the list and the column's name are stored, never a machine.

An empty list says why ("Empty states"): when discovery lists no machine, "No machines found" says cluster
discovery may be turned off in the machine config, with **Refresh**. A refused list (`PermissionDenied`) is no empty
list: as pock8s's forbidden list, its own block with the warning glyph says "No permission to list the machines", that
reading them needs the `os:reader` role, the server's words and **Retry**. Any other failure keeps its failure block.
**Refresh** and **Retry** are busy while they ask, and the activity bar runs, also when the list has no rows.

A refresh of a list with machines that fails keeps them, and nothing of them may read as the state of now. A line in the header,
"The last refresh failed. The machines show their last answers.", is in sight wherever the list stands. The failure itself, which
can be long, is the list's first item: a list that stood at its top shows it, one scrolled to a machine keeps its place. Each row
says "Last answer: Ready" with the glyph of unknown, muted, whatever the answer was, and so does a screen reader. A machine that gave
no answer then says so as before, and one that was still being asked "No answer yet". When the list answers again, a row stays old
until its machine has answered, and the cluster's health counts it as still asked.

Above the rows, scrolling with them, the list says what it found about the cluster as a whole (since 0.4):

- **Certificates.** The client certificate of the talosconfig and its CA: a warning with the date from 30 days before
  the end for the client certificate and from 90 days for the CA, a failure with the date once it has ended
  (`CertificateExpiry`, the clock through `CheckCertificates`). Only these two count: `os:reader` may not read the
  machines' certificates. The client certificate's date is the one stored at the import; the CA's is read from the
  stored CA through the port `CertificateDates`, the latest end of the bundle: during a CA rotation it holds the old CA
  and the new one, and the talosconfig works while one of them is valid. The periods: `WarningPeriod`, 30 days for the
  client certificate, and `CaWarningPeriod`, 90 days for the CA, since a new CA means new certificates for every machine
  and every talosconfig. Home shows the same notices on the cluster's row, worked out off the main thread, and no
  certificate line until they are known; one `CertificateDates` for the app parses each CA text once, off the main
  thread. Below a list that failed the notices stay, since an expired certificate is often why.
- **Version skew.** One warning when the members' Talos versions differ, from what discovery reports, naming
  each version, oldest first, with the count of its machines. Every difference counts, a patch release too. A skew
  between Talos and Kubernetes is not counted.
- **Cluster health.** Computed from the answers poctos already reads, not from `talosctl health`, whose checks
  need more than `os:reader`: each machine's status and the etcd status of every control plane node, asked at once,
  and beside them the etcd member list, asked of the control plane nodes in discovery's order until one answers it.
  One state, the worst of the findings, with how many machines are ready and how many etcd members are healthy of
  those that vote. A finding each for a machine not ready (its first reason), out of reach (unknown; its etcd status
  and member list failures are folded into it), or not asked; for an etcd member not healthy (its alarm), learning,
  or with no leader at the moment (leader id 0, not a learner, and no error but etcd's own `etcdserver: no leader`,
  which etcd adds whenever it has none; any other error is an alarm: unknown, as an ordinary election is, and counted
  for the quorum neither as healthy nor as lost. `NoLeaderWatch`: a poll is complete once every control plane node
  answered in it, success or failure; when a complete poll at least 10 s after the first that found no leader
  anywhere still finds none, it is no election: a warning on each member, and they count as lost, so the quorum is
  lost. "No leader anywhere": every voting member that answered has leader 0, alarms or not, and at least one
  answered; a node out of reach has no say. Answers kept from the poll before never count, and a fresh answer with a
  leader ends it); a voting member of the member list that is neither healthy nor one of the control plane nodes
  discovery lists (`EtcdMemberNotSeen`, a warning; a machine is paired with its member by the IP in the member's URLs,
  else by its short hostname, as "etcd's quorum and the only control plane" describes); an etcd status or member list
  not asked; a cluster with members
  but no control plane node (`NoControlPlane`, unknown); and the quorum, judged only once every control plane node
  answered or failed (see "The quorum when only some nodes answer"). etcd's alarms are the cluster's and every member
  lists them, so each is a finding of its own (a warning), never a lost quorum. Only a
  voting member's leader ends a `NoLeaderWatch`: a learner never campaigns and keeps an outdated leader id. A part
  that could not be asked never counts as healthy, and fewer healthy members than voting ones is never healthy. While
  machines are asked the report counts them and is progressing; none holds the others back. While the member list
  itself failed the health is not shown: the rows are the last answer. The report is worked out once per state, when
  the screen reads it. Findings sort worst first and fold after three with **Show all**. A finding of one machine (`HealthFinding.machine`)
  opens that machine as its row does, with the row's chevron, by touch, keyboard and screen reader, and Back goes to the line of the same
  finding, wherever it then stands. A finding
  of the cluster (the quorum, no control plane node), an etcd member that is no machine of the list, and a hostname two machines
  share open nothing and do not look as if they did.

#### The quorum when only some nodes answer

The phone sees the cluster from outside, and often only part of it: a
VPN that reaches one subnet, a node that is down, a firewall. A member that does not answer may be down, or merely
out of the phone's reach, so it says nothing about the quorum. The voting members that answer decide; learners do
not:

| What the voting members that answered show | Finding |
| --- | --- |
| At least one reports a leader | The quorum stands; no finding, however many did not answer |
| None reports a leader, for less than 10 s (`NoLeaderWatch.Lasts`) of complete, fresh polls | An election: each is "no leader at the moment", unknown; no alarm |
| None reports a leader, for 10 s or more of complete, fresh polls, and every control plane node answered | `EtcdQuorumLost`, a failure: "etcd has lost its quorum: none of the 3 voting members that answered has had a leader for 10 seconds or more." |
| The same, and some control plane nodes did not answer | `EtcdQuorumLost`, a failure, said as what the phone sees: "The etcd members the phone can reach have no leader: none of the 1 voting members that answered has had one for 10 seconds or more, and 2 of the control plane nodes did not answer. etcd has most likely lost its quorum." |
| No voting member answered: every control plane node failed, or only learners answered | `EtcdQuorumUnknown`, unknown: "Whether etcd has its quorum cannot be judged: 2 of 3 control plane nodes did not answer, and no voting member did." |

Why a single reported leader is enough, from etcd's Raft (`go.etcd.io/raft/v3`, `raft.go`, as etcd 3.5 and 3.6 run
it):

- etcd starts Raft with `CheckQuorum: true` (`etcdserver/raft.go`). A leader that has not heard from a quorum within
  an election timeout steps down to follower with no leader (`stepLeader`, `MsgCheckQuorum`: `becomeFollower(r.Term,
  None)`).
- A follower that hears nothing from its leader for an election timeout campaigns (`tickElection`, `MsgHup`), and
  `becomePreCandidate` and `becomeCandidate` both set `r.lead = None`. So a member cut off from the quorum reports
  leader 0 within one to two election timeouts: 1 to 2 s with etcd's defaults, a heartbeat of 100 ms and an
  `--election-timeout` of 1000 ms, which Talos keeps. A user can change both through the machine configuration
  (`cluster.etcd.extraArgs`); `NoLeaderWatch.Lasts` (10 s) is several election timeouts only as long as they are
  near the default, and an election timeout of 10 s or more would make an ordinary election look like a lost
  quorum.
- The maintenance `Status` call reports that leader id, and adds the error "etcdserver: no leader" when it is 0
  (`v3rpc/maintenance.go`).
- A learner is not promotable and never campaigns (`hup` returns early), so it keeps the last leader it heard of, for
  as long as it is cut off. Its leader id proves nothing.

A voting member that reports a leader therefore heard from a leader that had a quorum within about an election
timeout, far less than a poll's age. Two exceptions make that weaker than it reads: a leader with a membership change
still pending counts its quorum against a configuration in flux, and a leader whose disk stalls may keep its leadership,
and its followers report it, while it cannot commit a write. Neither is a lost quorum by Raft's rules, and neither is
judged here: the member's own alarms and errors are findings of their own. The reverse does not hold: no leader for a second or two is an ordinary
election, which is why it must last 10 s of complete polls of fresh answers (`NoLeaderWatch`) before it is a lost
quorum. Members out of reach have no say either way, so a real outage of two of three is lost once the one that
answers has had no leader for 10 s, and a phone that reaches only one healthy member sees the quorum stand. When some
control plane nodes did not answer, the finding says what the reachable members show, not more: the others may
have a leader among themselves, and the phone may be the one cut off. Tested in
`ClusterHealthTest` and `MembersViewModelTest`: a phone cut off from two of three with a leader on the third, the
outage of two of three once no leader lasts, a brief no-leader under 10 s, only a learner reachable, nothing
reachable.

Below the health the list says where the cluster's Kubernetes API is and offers the same cluster in pock8s, see "Open
in pock8s".

Each notice has its glyph and its sentence as one stop with the state as its state description. The table's header
sticks to the top while the rows scroll.

For a screen reader a header cell is a heading and a button with its sort as the state ("Sorted ascending", "Not
sorted"). A table row is one stop, read as one sentence, name and status first: "talos-worker-2, Warning: nodeReady:
kubelet is not healthy, worker, 10.20.0.22, Talos (v1.14.7)". A row of the phone's list says the same.
Tab goes from the title's actions through the header into the rows; the arrow keys move between the rows, past a failure's **Show all**, and stop at the first and the
last. Rows and table share one scroll position, so a resize that switches between them keeps the place.

### Open in pock8s

poctos hands pock8s the address of the cluster's Kubernetes API, and nothing else; pock8s finds its own cluster by it,
after its own unlock. **Both sides are built**: poctos's sender, released in poctos 0.5.0, and pock8s's receiver,
released in pock8s 0.4.0 together with it. The two were tried together on an emulator with debug builds (13 December
2026), not yet as release builds on a phone. poctos does not fetch a kubeconfig for pock8s: Talos gives one only to
`os:admin`, each one is a new cluster-admin certificate, and a credential would cross between two apps.

**The address.** `talosctl kubeconfig` writes the cluster endpoint of the machine config, so that is the address pock8s
most likely holds. `os:reader` may not read the machine config, but Talos names the endpoint first in the list of its
resource `KubePrismEndpoints.kubernetes.talos.dev` (namespace `k8s`, id `k8s-cluster`, `spec.endpoints`, each a host
and a port). `FindKubernetesApi` asks for it once a visit of the member list: when the list opens, opens again, or loads
again after an unlock or a granted permission. The 30-second refresh never asks again; **Refresh** asks again only while
the address is unknown, not while an API server stands in. Nothing is kept
by the resource's version. The order decides:

1. The control plane nodes are asked in discovery's order; one that is out of reach is passed over for the next. A
   cluster whose members name no control plane has its first member asked.
2. The first entry of the list is the cluster endpoint, exactly as the node orders it: never sorted, never made unique.
   Sorting would pick an API server, or KubePrism's own `localhost`.
3. No such resource or type, an empty list, a read the role may not make (`NotFound`, `UnknownResourceType`,
   `PermissionDenied`), or a first entry that is no address of the cluster (below): the API server of the control plane
   node that answered, its first address with the port discovery reports for it (`spec.controlPlane.port`), never a
   node that was out of reach. It is labelled as an API server, not as the endpoint: pock8s may hold another address.
   `KubePrismConfig` is no fallback, since it lists the same endpoints.
4. Any other failure (no valid certificate, a name or TLS version the node does not take, a protocol or server error,
   anything unexpected), no API server, or no node in reach: "Kubernetes address unknown". Such a failure is no answer,
   so no API server is made up from it. The address has no failure of its own; the machines' rows say what is wrong.

**What counts as an address.** The values come from a machine, so `KubernetesServer.of` is the one way from a reported
host and port to an address that is shown or sent. It takes a DNS name (labels of letters, digits and inner hyphens, 63
characters each, 253 in all) or an IP literal, and a port from 1 to 65535. Upper case is lowered and one trailing dot
removed. It refuses a scheme, a path, user info, brackets, a zone id, an underscore, spaces, controls and every
character outside ASCII, a name whose last label is a number, and what would point back at the phone: `localhost` and
names below it, 127.0.0.0/8, `::1`, its IPv4-mapped forms and the unspecified addresses. A host that is too long is
refused before it is parsed. The result is `https://host[:port]` with IPv6 in brackets, port 443 left out, and at most
255 characters, so a name of more than about 240 characters is refused too. It is drawn whole, through `UntrustedText`:
nothing leaves the app that the screen did not show.

**On the screen.** A heading "Kubernetes API", what the address is with the address under it (one stop for a screen
reader), then a sentence, the action, or both:

| pock8s on the device | Address known | Address unknown |
| --- | --- | --- |
| Takes an address | **Open in pock8s** | **Open pock8s**, which carries nothing |
| Too old to take one (before 0.4.0) | "This version of pock8s cannot be told which cluster to open. Choose the cluster there." and **Open pock8s**, which starts it as its icon does | the same |
| Signed by someone else | "The installed pock8s is not signed by its developer.", no action, nothing sent | the same |
| Not installed, or switched off | "pock8s, the Kubernetes app of the same developer, is not installed.", no action and no link | the same |

The block stands above machines only: a list that failed or is empty says why instead. What pock8s the device has is
looked up at every load before the rows show, which calls no machine, so the block comes with the rows and pushes nothing
down. While the address is asked, which takes up to the call's timeout per control plane node out of reach, its two lines
are placeholders ("Looking for the Kubernetes address" for a screen reader) and **Open in pock8s** stands disabled in its
place. pock8s is looked up again at the tap; the row then says what the tap found, and the sentence is then a polite live
region, so a screen reader announces it; on a visit or a refresh it is a line to be read like the others. If
Android refuses the start (an entry behind a permission, or a package replaced since the look), the row says what a fresh look finds: signed by someone else or not installed.

**The contract.** pock8s's side has to implement exactly this. The names are constants of `AndroidPock8sApp`, and
`Pock8sBridgeTest` pins what is sent.

| Part | Value |
| --- | --- |
| Package | `io.github.johnnycube.pock8s` |
| Activity | `io.github.johnnycube.pock8s.app.clusters.OpenClusterActivity`: exported, empty task affinity, `noHistory`, `excludeFromRecents`, translucent, and no `android:permission`: the entry can do no more than the launcher. poctos names the package and the action, not the class, and looks for an exported activity that answers them |
| Action and category | `io.github.johnnycube.pock8s.action.OPEN_CLUSTER`, `DEFAULT`. No data and no `BROWSABLE`, so no web page can send it |
| Extra | `io.github.johnnycube.pock8s.extra.SERVERS`, a string array of origins `https://host[:port]`: at most 8, each at most 255 characters. poctos sends one |
| What the receiver reads | As kubectl reads a `server`: a missing port is 443 and a bare trailing slash (`https://host:6443/`) is the same origin; an entry with any other path is dropped, not cut to its origin. It drops every entry that is not https (the scheme in any case), that is longer than 255 characters, or that has user info, a path, a query or a fragment; a zone id, a `%`, spaces, controls, direction marks or any character outside ASCII; an IPv6 address without brackets; a port that is not 1 to 65535 in plain digits (no sign, no leading zero); an IPv4 address written other than as four decimal numbers; a name whose last label is a number; and the phone itself (a `localhost` name, 127/8, 0.0.0.0, `::`, `::1`, and those within an IPv6 address). It reads the extra with `Bundle.get` inside a catch, from a copy of the extras whose class loader loads no class, so a value that does not unparcel, an unknown class or another type under the key is no request and no crash, and pock8s builds no object of the caller's itself; what Android reads of the intent before the entry starts is to be confirmed on a device. The first eight entries are read, the rest dropped unread, a null entry skipped; with no valid entry pock8s only opens. pock8s's `RequestedServer.parse` is as strict as poctos's `KubernetesServer.of`. The sender can be any app, so the receiver checks everything again |
| No extra, or no valid entry | pock8s only opens |
| Result | None is ever set, on any path, and poctos asks for none: the sender never learns whether a cluster matched |
| Flags | `FLAG_ACTIVITY_NEW_TASK` |
| In pock8s | One pending request in memory, never in saved state or a log, replaced by a newer one. It is handed out only while pock8s is unlocked and within 60 seconds of its arrival (elapsed realtime), and only while pock8s's shell is on the screen. A lock that begins after it arrived drops it; a lock its own return finds overdue (the background timeout fell due, or the device slept, while pock8s was away), or one that already held, keeps it, and the request waits for the unlock. One match opens without a question only when the request brought a locked pock8s to the front and the user unlocked for it, and pock8s did not go to the background between the request's arrival and that unlock: the trip marks the request for good, so the lock that follows it (Immediately, the timer, the return's check after a sleep), which keeps the request, cannot make it open unasked; a newer request that arrives while pock8s is away carries no mark, since it brought pock8s back itself. Then a bar says that another app asked. Every other request asks first, naming the cluster, its environment and server: one that came while pock8s was unlocked and in front, or unlocked in the background with no lock fallen due yet (no unlock was given for it: a request that finds the background timeout overdue, or the device slept while pock8s was away, brings pock8s back to the lock that was due and is the first case above), or locked with pock8s on the screen, and every request while a screen that holds input is open (an edit, a manifest, a shell, a port-forward, a cluster's settings, its sign-in, its server trust, the add flow with the QR scanner over it; a few typed characters, such as a filter, do not count). Several matches give a chooser; none gives a notice over the current screen that names the address. Nothing is opened or added then: no import starts from a request |
| Comparing | Origins only, both sides by the same host rules: https, the host lowered without a trailing dot, a missing port 443 (so `https://host` and `https://host:443` are one, never 6443), IPv6 by its canonical form. A registered `http://` cluster, or one whose host the rules refuse (a zone id), never matches; a registered cluster with a base path matches by its origin but opens only through the chooser; the phone itself is refused on both sides |

The pending request and a lock: the request arrives while pock8s may be locked, and waits for that unlock. Only a lock
that begins after it arrived drops it. What its timing leaves: a device that slept after the request arrived while
pock8s was away keeps it; a request that came while pock8s was locked keeps that lock's earlier time when pock8s goes
away after it and returns to a lock again, so it waits for the unlock and, since the trip to the background, asks first;
and on Android 14 and newer a frozen app whose held screen-off arrives on its return drops it, so the user sends it
again. The receiver itself needs no permission of the sender, and poctos holds none for it.

**Who gets it.** The manifest's `<queries>` names pock8s's package alone; without it Android 11 and newer hide whether
pock8s is installed. Any app can take pock8s's package name where pock8s is not installed, so before every send
`AndroidPock8sApp` asks Android whether the package carries one of pock8s's certificates (`hasSigningCertificate`):

| Certificate of pock8s | SHA-256 |
| --- | --- |
| The release key: the APK on GitHub | `eaca207a7af7b71d027974807c2c44ac3463b66c8b4d6f983b1b14d5336005e7` |
| Google's key for Android 16 and older: an install from Google Play there | `3e25cd34b066ff148fb89516dddae1c01153f9bd6b9135d5485b11fe89c5f343` |
| Google's classical key for Android 17 and newer: an install from Google Play there | `c4d70baba31150f891629685a2dfe73c617ede611f0b1dde6817833b1fe57f43` |
| Google's post-quantum key, "PQC" in the Play Console: the same install on Android 17 and newer | `b67f93dcba32049745e6c4d4cba0f86b80a3b957772c3dededc7aafd245d8012` |

Google signs one APK with all three of its keys, and Android 16 and older see only the first of them. poctos 1.1.1 does not know that one, so
there it calls a pock8s from Google Play signed by someone else. poctos 1.1.0 and older know the release key alone.

Android says yes for the one signer, and for an earlier signer that handed over to it by a signature of its own; an APK with several signers
at once is refused, also if one of them is in the table. Android 17's source reads an APK signed by both keys for Android 17 as the
post-quantum one following the classical one, so the classical certificate would do there today. The other is listed as well, for an APK that
names it alone. No install that carries one of Google's was seen on a device yet. The key that signs pock8s's uploads to
Google is not listed: no installed app carries it. A debuggable poctos also accepts a debuggable pock8s, for the emulator; a release never
does. The tap runs in `ClusterSessions.whileUnlocked`: while poctos is locked nothing is sent, a lock
between the tap and the send stops it, and an unlock does not send it late.

`verifyReleaseManifest` fails on any other `<queries>` entry and on `QUERY_ALL_PACKAGES`. The bridge adds no permission
and no exported component to poctos.

Tests: `KubernetesServerTest` (hostile hosts and ports), `FindKubernetesApiTest` (the order and every fallback),
`KubernetesAddressTest` (the two resources against `FakeApid`), `Pock8sUseCasesTest` (the lock), `Pock8sBridgeTest`
(Robolectric: the intent, the signer, every state), `ReleaseManifestRulesTest`, `MembersViewModelTest` (once a visit),
`ClusterNoticesUiTest` (headings, stops and the button) and the goldens `members-bridge*`. Robolectric has no
`hasSigningCertificate`; its test brings a stand-in, so Android's own answer is seen only on a device.

### Machine screen

Sections, each with its own answer or failure: status (stage, ready, unmet conditions), version (tag, architecture,
platform, short SHA), memory (used of total, with a bar and the percentage in words) and load (1, 5, 15 minutes),
services (unhealthy first, with the health message), and on control plane nodes etcd (this member's status, leader
or follower or learner, database size, raft index and term, alarms, and the member list). A worker is never asked
for etcd.

A machine of which every part failed says so once (`wholeFailure`): one failure with what to do and **Retry**, then the logs and the
actions, whose hold and last write are wanted exactly then. Failures of the connection count as one whatever broke it, since the
calls of one outage end in a timeout here and a refused connection there; the status part's is shown. Any other failure counts as one only when
every part has the same sentence. One part that answered keeps every part in its place.

In one column the order is status, services, etcd, memory and load, version, storage and network, logs, actions: what is wrong with a
machine comes before the rest, and never below the buttons that reboot it. With 640 dp of its own the machine reads in two columns, as
pock8s's detail does on wide windows: status, version, memory and load, storage and network, logs and actions on the left; services
and etcd on the right, in sight beside the status. Each column scrolls on its own. A resize between one and two columns, as when the phone is
turned, keeps the section that stood at the top of the column scrolled last, and how far into it (`PartsPlace`): with two orders the same
offset would be another place. The column without that section starts at its top. The width is the
machine's, not the window's, and grows with the font size: beside the member list on a 1280 dp tablet the machine has
about 740 dp and two columns; beside it on a medium window about 400 dp and one. In one column the content keeps to
760 dp, in two to 1200 dp, and the title's actions end where the content ends. A failed refresh leads the first column
and scrolls with it, above the last answers, so a long TLS message never takes the parts' room or is cut.

Since 0.3 every service row opens that service's log, and a **Logs** section opens the kernel log. Since 0.4 a
section **Storage and network** above the logs opens the machine's areas (below). These rows are targets as the member rows are: the whole width, a chevron, and while their log is open beside the
machine, the selected tint with the accent bar and "Open" as the state for a screen reader (`opensBeside`; `selected`
would make the row a toggle on Android). A service's health message
stays outside the target, with its own **Show all**.

Since 0.6 a section **Actions** after the logs holds the write window, **Reboot** and **Shut down**, and the
machine's last write (see "Writes").

### Logs

A service's log (`talosctl logs <service>`) or the kernel log (`talosctl dmesg`) of one machine, followed. The
viewer is pock8s's, so the two apps read alike: the source as the title with the machine under it and the number of
lines, a filter field, the toggles and **Copy**, then the log, oldest line first, in the `terminal` face. Compact
windows wrap long lines and put the filter over the toggles; medium and expanded windows keep a line to a row,
scrolled sideways as one, and put the filter beside the toggles. The log decides by its own width, not the window's:
below 600 dp times the font scale, as beside its machine on a medium window, it wraps and stacks like a phone. A large
font (1.3 and more) wraps by default at every width, moves **Copy** into the title as an icon, and drops the kind of
log from the line under the title. A wrapped line hangs its continuation by about two cells. On medium and expanded windows the log sits beside its machine, as the machine beside its member list
(`PaneLayout`).

- **Follow and pause.** While following, each batch scrolls to the newest line. Scrolling back pauses at once; a
  pill counts the lines that arrived since and jumps back, and so does scrolling to the very end. Unlike pock8s,
  **Follow** is also a toggle in the toolbar, so a keyboard or a screen reader can pause and follow without a
  gesture. A line that has the keyboard's focus or a screen reader's pauses too ("Keys"). **Wrap** follows the
  window until the user chooses.
- **Filter.** Case-insensitive text, matches in semibold on a tint: the tint alone is 1.6 to 2.0:1 against the ground. The
  field shows no label; its placeholder names it while it is empty, and with text in it a screen reader finds the name beside
  the text (`fieldName`), as a description of the field would be read in place of what is typed. The app's notes between
  the lines are hidden while
  filtering, and "No line in the buffer matches" offers to clear it. One second after the last letter a screen reader
  hears the result once ("What a screen reader hears by itself").
- **Height of a line.** About 20 dp, less than the 48 dp of every other target: a log is read as a page, and at 48 dp a phone
  shows a dozen lines. With **Rows and keys** on Large ("The app's settings") a line is at least 48 dp high, its text in the
  middle, and all of it takes the tap. Each line is a button for a screen reader, and the site's accessibility page says so.
- **A line in full.** A tap opens the line in a sheet (a popover on wider windows), with **Copy line** and, for a
  line the gateway cut at 16 KiB, a note that it is the beginning. The text is selectable for partial copies, as in
  pock8s: a selection's Copy goes through the app's clipboard like
  **Copy line**, sensitive, without the renderer's marks and without control characters, and its menu offers Copy and
  Select all only (`LineSheetCopyTest`).
- **Copy** takes the lines shown, without the app's notes. Lines of a node hold a token more often than they should,
  so both copies are sensitive (see "Clipboard"). A copy holds at most 200,000 characters, the newest whole lines, so
  it fits Android's Binder limit; the screen says when it took fewer than it shows, and when the copy leaves the
  clipboard.
  The control characters a terminal acts on are left out of a copy, as of every copy of the app ("Clipboard"), so a
  pasted line cannot hide or run text (paste-jacking); a line stays one line, so a line break inside it becomes a
  space, as a lone carriage return does.
- **Memory.** A ring of 5,000 lines and 2,000,000 characters, oldest first out; a note at the top says how many lines
  it let go. A new follow starts with the last 500 lines of a service and the whole kernel buffer. A line arrives
  through talos-kmp's `LogLimits` (lines up to 16 KiB, 4 MiB buffered); lines that came faster than the app took
  them are marked where they are missing. The screen gets a snapshot at most every 100 ms.
- **When it stops.** The stream runs only while the screen is shown, as pock8s's: five seconds after the screen left
  (Back, the app in the background) it ends, and a rotation does not reconnect. It runs through `WhileUnlocked`, so a
  lock ends it before the sessions close and no failure of the closed client is shown. Coming back, an unlock, a
  granted permission and **Retry** follow again from the lines kept, asking only for new lines, with the note
  "Followed again" where lines may be missing. A stream that ends or breaks keeps its lines under a banner that says
  why, calm, with **Follow again** outside its scrolling text; a stream that breaks after lines came says only that
  the connection broke, not the unreachable text with its CA hint, since the node was reached. A log the node does not
  write to looks like one still opening, as Talos does not say when a stream opened: until then only the activity
  runs, and after five seconds it stops and "No lines yet" says the log is quiet (an opening log is not
  known to be empty). A failure before the first line (refused, unreachable, TLS, local network) takes
  the log's place, with **Retry** or **Grant access**. A log the machine does not have fails as the node's answer.
- **The place.** A paused log keeps the line at its top past a lock, which takes the screen away (`LogPlace`, in the ViewModel's
  memory); if the buffer let go of that line, it begins at the oldest one left. After process death it starts over.
- **The line being read.** A full buffer drops its oldest lines also while the log is paused. The one line that has the
  keyboard's focus or a screen reader's stays, above the note of the missing lines, for as long as it has it and the log does not
  follow; **Copy** does not take it. The log scrolls to it only if it was in sight when it was dropped: who scrolled on from it,
  with the wheel or by touch, stays at the line they read.
- **Nothing of a log is saved.** Saved state holds the filter, where the cursor stands in it, follow and wrap. After a lock
  the field shows the filter before the lines are there again. Lines live in the ViewModel's memory
  only. Closing the log (its route leaves the stack) ends the stream at once and lets go of the lines and the choices.
  A lock keeps them in memory, as it keeps the machine's answers: the lock screen and `FLAG_SECURE` hide them, and
  reading a process's memory is outside the threat model.
- **Untrusted.** Every line, the service id and the failure text go through `UntrustedText`, and labels a screen
  reader says (the service row's action, the opening activity) use its escaped text; a row draws at most 2,000
  characters of a line, the sheet the whole line.

### Machine areas

Since 0.4 **Disks**, **Mounts** and **Network** are rows of the machine screen, each with the
`talosctl` command whose answer it shows, and each opens a route of its own, `Area`. A node with pods has a link and
addresses per pod and a mount per volume; inline they would make the machine screen endless on a phone, and as
screens of their own they are asked only when opened. The title says the area, the line under it the hostname and
node.

- **Disks** (`talosctl get disks`, `Disks.block.talos.dev`): device path, size in decimal units, transport, model,
  serial, and read-only, rotational and optical drive as words.
- **Mounts** (`talosctl get mountstatus`, `MountStatuses.block.talos.dev`): target, source, filesystem, volume,
  read-only and encrypted; sorted by target.
- **Network** (`talosctl get links` and `addresses`): two calls, failing apart. A link with its operational state
  by glyph and word (up healthy; down, lower layer down and not present a warning on a physical port, Ethernet or
  InfiniBand without a kind, or on a link that carries an address, and suspended on any other link, since every node
  keeps tunnel links such as `tunl0` and `sit0` that stay down; dormant suspended; testing progressing; unknown, as the
  kernel reports a loopback, unknown), its
  hardware type as a word from its ARPHRD number (1 Ethernet, 32 InfiniBand, 768 IP-in-IP, 769 IPv6 tunnel, 772
  loopback, 776 IPv6-in-IPv4, 778 GRE, 823 GRE over IPv6, 65534 no hardware header: the types Talos nodes show;
  others say their number), its kind, hardware address, MTU and speed. An address with its link and scope. With
  640 dp of its own, links and addresses stand in two columns.

Each list is lazy, with a stable key per item, and keeps the first 500 items (`AREA_ITEMS_SHOWN`), then says how many
more the node listed: a node with many pods has thousands of links. A detail part longer than 64 characters is cut
on its own, so a long model or kind never pushes the MTU, speed or serial out. A failed call shows its failure in the
list's place with the action that can help. A list the node answered with nothing says so in an empty state ("No
disks", "No mounts", "No links", "No addresses"), with why it can be empty; a refresh asks again. A node whose Talos lacks the
resource type answers `UnknownResourceType`, said calmly ("This machine's Talos version does not have …"). Every text
from the node goes through `UntrustedText`. Each area has its own refresh and "Every 30 s", kept in its saved state.

### Refresh

Pull to refresh and a refresh button on every screen that asks: the member list, the machine and its areas. "Every 30 s" turns on a periodic refresh while the screen is
in the composition; the choice belongs to the screen's ViewModel and its saved state, so it survives recreation,
process death and a lock. The ViewModel belongs to the activity, so the choice also stays on when the user leaves
the machine or the cluster and comes back, for as long as the app runs. The ViewModels of a cluster's screens are in a store
of that cluster (`ClusterScreens`): when the cluster is removed, by Remove or by Reset vault, every one of them goes with its
saved state, also one that follows a write; what holds the machine after the write stays ("One write at a time"). A locked app shows the lock screen instead,
so the timer stops and nothing polls behind it; a refresh that races the lock asks nothing. The timer starts no load while the
last one still runs (`ScreenLoad`): nodes that do not answer can take longer than 30 seconds, and a load begun anew each time
would never end and leave the answer from before the outage. A refresh by hand, an unlock and a route opened again do start
anew. The timer also pauses on
what asking again repeats until something outside the app changes (`TalosFailure.repeatsUntilFixed`):
`TlsVersionUnsupported` or `ServerNameMismatch` on every endpoint (`everyEndpoint`), `Unauthenticated`, the client
certificate refused, `UnaskableNode`, a machine without a name to ask it by, or `InvalidEndpoint`, a cluster without a usable
endpoint.
Every screen follows the same rule: the member list pauses when its list failed that way; a machine or an area when
it could not be asked at all for that reason, or when every one of its parts failed that way. Anything else polls on: a node out of reach or slow, such as one
that reboots, comes back, and a part that answered may answer again. A pause is never silent: the toggle stays on, says "Paused" to
a screen reader, and a line under the title says that polling waits for a refresh that gets an answer. A refresh by
hand still asks. After an unlock or a granted local network permission every screen on the stack loads again by
itself, and polls on if the choice was on; a ViewModel whose route was closed loads nothing until it is opened again,
and then refreshes at once, its last answer under the progress line as any refresh's. A refresh
keeps the shown content as it is, at full strength and open to a tap, until the answer replaces it; the progress line says that
it runs. Until 0.6 the content was dimmed, to 1.7:1 at the worst, which with "Every 30 s" and one silent machine was a third of
the time. The Actions of a machine stay live too: the sheet of a write reads its own plan when it opens.

#### What a screen reader hears by itself

Little, and each thing once (`Announcer`, a polite live region that goes after three seconds). Nothing is said of the first
answer of a visit, which the user came to read, unless it is a failure that ends the first load, and nothing with a name from a
machine in it.

| When | What | How often |
| --- | --- | --- |
| A refresh, also one of "Every 30 s", finds another health of the cluster than before, other machines that do not answer, or another number of ready ones | "Cluster health: Unknown, 2 of 3 machines ready" | once per change, when every machine answered or failed; see below for one that comes and goes |
| A refresh gets no answer where the one before got one | "The refresh got no answer" | once, not at the polls after it |
| A refresh is refused as a whole, every part of a machine or an area too | "The refresh was refused: the certificate's roles do not allow it", or "…: the node rejected the client certificate"; for any other failure "The refresh failed"; a resource this Talos does not have is an answer and no failure | as above |
| The first load of the machines, a machine or an area brings nothing | "Loading got no answer", "Loading was refused: …" or "Loading failed": "Loading this machine" was said, and nothing would follow | once; not again after Back or a turn |
| A log does not open | "The log did not open: no answer", "…: the certificate's roles do not allow it", "…: the node rejected the client certificate", or for any other failure "The log did not open"; the failure itself stands on the screen | once; not again after Back, a turn or an unlock, where the log is asked for again; again after **Retry**, for another failure, and once the log had opened |
| A refresh by hand runs longer than 400 ms | "Refreshing the machines"; the bar that shows it says nothing, as TalkBack reads no bar that appears | once per tap |
| A refresh by hand ends | "Refreshed", unless one of the first two is said: that is, only when nothing changed since the last sentence; never before its answer, however long it took to begin | once per answer; of two within a second TalkBack says one |
| A poll that finds the same | nothing | - |
| The log's filter changed and the typing rested for a second | "12 of 500 lines" or "No line matches" | once |
| A tap on **Open in pock8s** finds another pock8s than was there | the sentence of "Open in pock8s" | once |
| The scanner read no code for 15 seconds | its line, "Not read yet. …" | once |
| The write window opens | "Write window open, 9 minutes 59 seconds left.", a second after the prompt is gone: TalkBack drops what is said before | once |
| A write goes on | each sentence of its progress view by itself, when it comes | once |

A time that runs is drawn every second and not read out: the chip of the cluster and the line of the write window say what
was left when the screen reader came to them, and the new time when it comes again (`heldWhileRead`).

Short written forms are said in words, from one place (`ui/spoken/Words.kt`): "3.2 GiB" as "3.2 gibibytes", "1000 Mbit/s" as
"1000 megabits per second", the clock 9:41 as "9 minutes 41 seconds", "5 min ago" as "5 minutes ago", and a dot between two
parts as a pause. The words are the description beside the drawn text, which stays as it is; the number is the one drawn. Dates
and the hexadecimal ids of etcd members are said as they are written, and so is the label of "Every 30 s": the description of a
control with a drawn label begins with that label, by which Voice Access finds it.

A message that goes by itself stays as long as Android recommends for it (`recommendedTimeout`, from
`AccessibilityManager.getRecommendedTimeoutMillis`, the setting "Time to take action"; Android has a time for what is read and one
for what has controls, and the longer one counts), and so would a limit on how long the app
waits for the user. Limits that protect something do not follow it: the write window, the lock and the clipboard.

A machine that goes silent, or is no longer ready, is said also when the cluster warns already, and so is the next one. One
that comes and goes must not talk all the time (`News`): of ten answers, five minutes of "Every 30 s", two changes are said
as they come; after these a poll's change is said once it has stood for three answers. So what lasts is always said: with
its third answer at the latest, and beside a machine that comes and goes at every poll at most 8 answers after its first. Who taps
**Refresh** hears every change since the last sentence, at once.

The state of a service that is not healthy is said in the app's word before what Talos reports ("Failed").

### The app's settings

One setting, **Rows and keys**: Compact, the default, or Large. It covers what takes a tap and is lower than 48 dp
otherwise, and in poctos that is a line of a log. Such a row takes its height from `denseRow` (`ui-kit`), which reads
`LocalLargeRows`, provided at the app's root from the stored setting, so a choice applies at once.

- **The screen** is a heading, **Appearance**, and a radio group whose rows say what each choice means. A choice is stored at
  once and asks nothing: it protects nothing. One that could not be stored changes nothing, and a line under the group says
  so, politely for a screen reader, until a choice is stored or the screen is left.
- **The store** is a properties file, `settings/app.properties` in `noBackupFilesDir`, and not the database: the setting
  holds from the first frame, before the unlock. It is read once at the start and replaced in one step. No file, an unknown value
  and a file that cannot be read all mean Compact. It holds no secret and is not encrypted. Resetting the vault leaves it.
- **Checked** by `FileAppSettingsStoreTest`, `LogsUiTest` (every line at least 48 dp high in every width class and on
  a phone of 320 dp, at font scale 1 and 2, wrapped or not), `SettingsUiTest`, and through the whole app by `RowsAndKeysTest`.

### Context chrome and layout

As in pock8s, with the cluster and the node as the two context values: a dock with a home button, the cluster chip
(with its role marker) and the node chip on compact and medium windows; a rail with the clusters and a breadcrumb on
expanded ones. Names are shortened there with one ellipsis and no count of what is left out; a screen reader gets them whole.
From 1.3 times the font size up a name gets two lines there, and the chips, the tiles of the rail, the dock and the breadcrumb
grow with it. In the dock the machine then goes below the cluster where the two do not fit side by side.
Medium and expanded windows show the machine beside the member list it was opened from: the list takes
45 % of a medium window's content and 38 % of an expanded one's, the machine the rest. The open machine is the
selection; it lives on the drill stack, which is saved, so rotation, resizing and process death keep it. Until a
machine is open, the pane beside the list says what opens there: "No machine open" while the list loads or
shows machines, "No machine to open" when it is empty or failed. On a medium window the list keeps its 45 %, so opening
a machine moves nothing. On an expanded one it takes pock8s's 1.4 to 1 beside the empty pane, so a tablet still shows
the table, and narrows to its 38 % and its rows when a machine opens. Compact shows the machine alone, and Back returns to the list. Tab goes from the list's pane to the
machine's. The status language,
the activity indicator (400 ms delay, 500 ms minimum, placeholders in the rows' geometry) are pock8s's; the look is
poctos's own (next section).

A window with less height than 320 dp times the font scale is short (`LocalShortWindow`): a phone held sideways with
large text. It shows one pane, has the rail instead of the dock, the title and the controls of a screen scroll away with its
content (`ScrollAwayHeader`; in a log a button brings them back), and a sheet takes the whole height. The chrome and the
panes keep clear of the camera hole, and so do the two questions over the whole window, "Remove cluster?" and "Start over?"
(`Overlay`, `clear`), whose answers also stay above the navigation bar. The panes end above that bar, or a taskbar,
in every layout: with the dock the dock keeps clear of it, with the rail the panes do (`PanesUiTest`, `AboveTaskbarTest`). The
last entry of a screen can always be scrolled into reach, as in pock8s. A log, the one screen with a field above its lines, ends above
the on-screen keyboard (`aboveKeyboard`), and its newest line stays in view while it follows. The machine beside its log ends
above that keyboard too, and so does the member list beside a machine while a hostname is typed in the machine's sheet. On a phone held
sideways the keyboard leaves about 110 dp: until it closes, the log's title, machine and count give their place to the filter, with
**Follow**, **Wrap** and **Copy** beside it, and to what fits of the newest line (`typingInLittleHeight`). Where the filter would keep less
than 140 dp there, the three stand under it, on a narrow phone with the largest text partly under the keyboard. At the largest font sizes no whole line fits beside the
filter; there the filter scrolls away with a swipe in the log. About, the settings, the licences, the import, an empty Home, the lock screen,
the database's screen, a machine and its disks, network and mounts keep their lines narrow and scroll from all of the pane.
In an expanded window every list and
scrolling text has 72 dp of room at its end (`listEndRoom`), none while the keyboard is open or where the window is lower than 480 dp:
the taskbar that a swipe brings on a tablet floats over the app, and Android reports 32 dp of the 101 it draws. A
sheet stands above the on-screen keyboard. The button of a write is below the
field; only where little height is left and the width holds its whole label and a useful field does it stand beside it. While
one types, the sheet scrolls so that the machine's name, what is typed and the button are in sight together, the last two
first. On a phone held sideways the sheet opens at its title and what the write does, and ends at the field: **Keep running**
is a scroll away, and the close button in sight does the same.

The button that acts and the way out of a question ("Keep running", "Cancel") have a column each, the way out at the
start and the act at the end, at every height of the window and while the on-screen keyboard moves (`WayOutAndAct`,
`AnswerPlacesTest`): a finger on its way to one never finds the other. The close button of a sheet and the area beside it
are ways out too, and the moving sheet can bring the act there. So a button that destroys or stops something, **Reset vault**
included, takes a touch only once it has stood at its place for 300 ms (`pressedOnlyWhereItStood`). A key, a switch and
a screen reader press what they are on, at once.

The app follows the system's light or dark setting and offers true black.

### Keys and pointer

One list in the code, `AppKey` (ui-kit), holds every key of the app. A screen offers the keys it can answer
with `Modifier.offersKeys`; `ScreenKeys.available` is what works now, and the same list answers the keys (`KeyHost`),
fills Android's overview (`ShortcutOverview`, `MainActivity.onProvideKeyboardShortcuts`) and is compared with the table of
the guide (`KeyboardGuideTest`).

| Key | What | Where |
| --- | --- | --- |
| `/` | the filter | a log |
| Ctrl+R | refresh | member list, machine, areas |
| Up, Down | the rows | the member list, offered while the focus is in it |
| Ctrl+1 to 9 | the cluster in that place of the rail and Home, at every width | everywhere |
| Esc | closes the top sheet as its close button does, or goes back | wherever there is something to close or to go back to |

- **No key starts, confirms or shortens a write or a removal, opens the write window or passes the lock.** The keys exist only
  inside the unlocked app; the lock screen has none. A new key is a decision: `KeysTest` holds the list, and
  `MachineKeysUiTest` presses every key on every control of the machine screen and of its sheets.
- The lock counts at once: `ScreenKeys` asks it for every key and for the overview, so nothing happens between the lock and
  the frame that takes the screens away.
- While a sheet or a question is open only Esc acts. A key held from before it opened does nothing in it until it was let go.
- A key acts on its first press, not on its repeats, and those go to nobody, so a `/` held a moment longer types nothing into
  the filter. When the window loses the focus the held keys are forgotten, as their key up goes elsewhere. Esc acts when it
  is let go, unless Android took it away (`FLAG_CANCELED`), and is always taken, or Android turns it into
  a second Back. The character decides for `/`, which is on another key on many layouts; a dead key in its place is none.
  With Alt or Meta no key is the app's.
- A press that did not begin in poctos's window does nothing in it, from its first repeat to its release, whatever the
  key. Android hands a held key to the window that gets the focus next, so the Enter that confirmed the system's
  prompt would go on to press what has the focus in poctos, the button of a typed reboot included. `OwnPresses` is the rule, and
  `MainActivity` asks it before anything else in the window gets the key. A later part of a press whose first key down
  went elsewhere, to a keyboard app for one, counts by the time the key went down; a repeat that claims to be a press
  of its own, as some remote keyboards send, does not. Back is the exception: Android handles it before the window's
  keys, so a Back held since another window may still go back when it is let go. It starts and confirms nothing.
  TalkBack and Switch Access press by actions and not by keys, so the rule does not meet them. The scanner's own
  window has only **Close**, which starts nothing, and Android's own buttons press on a key down of their window, so it needs no
  such rule; a key held since the scanner is one of another window in `MainActivity`.
- A press that loses the window's focus on its way is over. Its canceled release still arrives, so the button lets go of it, and
  Compose clicks on it as on any other. So a `DestructiveButton` (a typed reboot or shutdown, the removal of a cluster) takes it before
  its click, and nothing is confirmed. Every other button may still click then. None of them
  sends a write, and only one removes something: the lock screen's reset, offered below Unlock after a failure that another
  unlock may not get over, and only where it has stood still for a moment.
- As soon as a field has the focus a keyboard app sees every key before poctos does. `/` moves the focus on its press, so its
  repeats are taken before the keyboard app (`ScreenKeys.watchBeforeKeyboardApp`), or it would type them into the filter.
- With two panes the one with the focus answers, or else the one opened last.
- The overview is a window of the system without poctos's `FLAG_SECURE`, so it says "Open cluster 2" and never a name.

The focus, one rule for a keyboard and a screen reader (`FocusMemory`, `LocalScreenReader`): what opens gets it, Back
returns it to the row one came from, and a rotation, another layout or a lock in between keeps it on the control it was on.

- A screen that opens gives it to its title (`screenTitle`), which is no stop of Tab and shows no ring: the next step goes
  into the screen. Each step of the import does the same, and the screen of a database that does not open (`DatabaseScreen`).
- A row that leaves its screen says so (`rememberLeaving`), and Back goes to it.
- A control is found again in another layout by its key (`focusPlace`). What is saved are keys and routes, never a text; a
  context of a talosconfig is remembered by its number. A text field that is typed into keeps the focus for a touch too, also
  when the device is turned and its on-screen keyboard comes back later than the window, and so does one in a sheet
  (`keepsFocusInSheet`), the typed hostname for one: saved is that it had the focus, never its text. A field that gets the focus back
  opens the on-screen keyboard only where it was open before; a turn closes it first, so one that closed within the second
  before the window went counts as open. Held sideways the keyboard app may open for the new window before the field takes input, and
  then closes itself, on a busy device seconds later: one that closes within 5 seconds of the first opening there, or within 1.5 of
  the last, is asked for again. The price: who closes it right after a turn sees it open once more.
- A list draws only what is in sight: a row out of sight in the new window is scrolled to, then gets the focus
  (`PlacesInList`).
- A sheet takes the focus without giving it to a button, keeps Tab inside, also the first one after a click, and gives
  the focus back to what opened it (`focusAfter`). A screen reader is brought to its title. While it is open the dock, the
  rail, the breadcrumb and the other pane are out of a screen reader's reach too, as the sheet covers its own pane only
  (`ScreenKeys.coversPane`); they are drawn as ever, and a touch on them acts.
- Never to a write: after the sheet or the progress view of a write it goes to **Show progress** while the write goes on,
  else to the button of the write window. When the window opens it goes to **Close window**, and back to **Open write
  window** when it closes.
- When the focused control goes away, the focus waits at the start of its pane, without a ring (`QuietFocus`): without a
  focus no key would arrive.

Tab follows the reading order and reaches every control. A screen reader reads the band of the demo first where there is
one (`Modifier.readBeforePanes`), as it says of all that follows what it is, then each pane to its end, the pane opened first
before the next, then the rail, the dock or the breadcrumb. A screen that opens still begins at its title, with the band one
step back. What is one stop says one sentence: where a row or a control has a description, its drawn texts are silent, or
TalkBack would say them after it. A log is one stop of Tab, with the arrow keys inside, and so is a
list with nothing to press (`Modifier.readByKeys`). Who only touches the screen sees no focus move; the ring shows once a key
moves the focus, also the first one after a click. A screen reader's own focus is read from the events the app sends to it
(`ProvideScreenReader`), and of the control only its test tag. With a screen reader the focus moves 300 ms after a screen
opened, came back or was unlocked: Android tells it only of controls it knew before. In a new window, as after a turn, and
behind the prompt of the lock TalkBack looks at no focus until the window stands still and then begins at the first text;
the app brings it from there to the control that has the focus, once (`FocusMemory.bringReader`). The same when
a sheet opens or closes, and when the write window opens behind the prompt: TalkBack may choose the first text of the
screen before it hears of the focus. Where TalkBack is on that control already nothing is due, and its next step is the user's.

What scrolls by itself takes a screen reader nowhere. In keyboard mode, which a typed PIN is enough for, Compose 1.13
reports after every scroll that the reader went to the control that has the focus, and Android then takes its place away: a
followed log would start TalkBack anew at each line. The app turns that report off (`leaveScreenReaderInPlace`).

The pointer. Hover is a tint and never the only sign of anything; a link shows the hand. The tooltip of an icon-only
button is its content description, after half a second under the pointer or with the keyboard's focus, until the
button is pressed. It is drawn in the app's window, under its `FLAG_SECURE`, and hidden from screen readers, which
read the description from the button. There is no right-click menu: no row has a long press, and every action has its
button.

### Empty states

A list or pane with nothing to show says why, never with made-up rows. The demo cluster is no exception: it is a cluster
of its own, comes only when asked for, and says what it is in every place (see "The demo cluster"). One component,
ui-kit's `EmptyState` (and `EmptyPane`, which centres it in the space it has and scrolls when it does not fit), has the
same shape in both apps: an icon of the app's set (40 dp, muted), a short title, one sentence that says why the list is
empty and what to do, and at most one action under it. TalkBack reads the title and the sentence as one heading; the
action is its own stop. The muted sentence has a contrast of 5.9:1 in the light theme, 7.2:1 in the dark one and
8.6:1 in true black. The cases are told apart:

- **Nothing exists yet**: the member list with no machine in discovery, a machine's area the node answered with
  nothing, a log without a line yet or one that ended without a line (**Follow again**).
- **Filtered to nothing**: the log's filter, with **Clear the filter**.
- **Nothing open**: the pane beside the member list until a machine is open says what opens there.
- **An error** keeps its failure block, and a refused list its own block (see "Member list"), never an empty state.

`EmptyState` and `EmptyPane` take `announced`, as pock8s's do: the stop becomes a polite live region, for an empty state
that comes as the answer to what the user did (pock8s: an apply's unknown outcome); only for the app's own words. No
empty state of poctos is such an answer today, so none sets it.

### The demo cluster

A cluster made up inside the app, for people who have none at hand. An empty Home offers it under **Add cluster**, and Add
cluster at the end of its first step (**Try the demo cluster**), both only while it is not there. Nothing adds it by itself, and
nothing before the unlock: Home and Add cluster are behind the lock. It is in every build; no build has another demo.

**What it is.** A row in the database as any cluster's, with the id `demo-cluster`. The id alone makes it the demo: an import
gives every cluster a random id, so none can become it, and a cluster of the user's own that is called "demo" is none. The row's
endpoints are under `.invalid`, which never resolves (RFC 6761); the text in the place of the CA says that it is no certificate, and the
fingerprint is a constant of 64 hex digits that is not computed from it and belongs to no certificate. It has no client certificate and
no key, so nothing is stored in the vault, and no end date is shown or warned about.

**Its sessions** are `DemoSession`s of the module `data-demo`, which depends on `domain` alone and has no socket, no file and no
Talos API in it. `DemoSessionFactory` stands in front of `TalosSessionFactory`: it answers for the demo's id without reading the vault,
and hands on every other cluster. Lock, unlock and removal treat its session as any other.

**Its data** is three control plane machines and three workers: `demo-cp-1` to `demo-cp-3` and `demo-worker-1` to `demo-worker-3`, on
addresses that RFC 5737 and RFC 3849 keep for documentation, with an etcd of three members, services, disks, mounts, links and
logs. `demo-worker-3` is in trouble (its kubelet is unhealthy, its memory is nearly full, it runs an older patch release) and is mended
by a restart. A log goes on with a new line every four seconds. No name of a vendor, a person or a real cluster is in it, and no
date: times count from the start of the app's process.

**Its writes.** The certificate it claims has `os:operator`, so reboot and shutdown are there, behind the unchanged steps: the
write window with a fresh authentication, the plan with etcd's quorum, the confirmation with the typed hostname, the ticket, and the
following afterwards. `DemoWrites` takes the ticket as the write channel does and refuses the same ones, then changes the machines in
memory: a rebooted one leaves after 5 s, is away for 15 s and starts for 8 s; one that was shut down stays away for 3 minutes and then comes
back by itself, which no real machine does. The confirmation and the progress of a shutdown say that, and leave out the sentence that a
real machine stays off until someone powers it on. The machines and the log of
the writes are in the memory of the process: a lock, a removal of the demo and **Start over** leave them as they are, and a new process
has all machines running. No step of a write asks whether the cluster is the demo:
`noStepOfAWriteKnowsTheDemo` reads the sources of the steps for it, from the view model and the sheet to the prompt and the send.

**How it is marked.** By a word, never by a colour alone: "Demo" on Home's row, in the chip and in the rail; "Demo cluster demo, …"
for a screen reader; a band under the chrome, "Demo: made-up machines. Nothing is sent.", which a screen reader comes to before
the title of the screen, which is no live region, so it interrupts nothing, and which gives its height back in a short window and
while the keyboard is open; and "This is the demo. No machine is touched." in the confirmation and the progress of a write. Held
sideways with the keyboard open, a phone shows no breadcrumb either, and the demo's place in the rail can be scrolled out of
sight: while someone types there, only the hostnames and the log lines may say "demo". Its removal has
a text of its own, as there is no certificate to delete. "Open in pock8s" is not shown: there is no Kubernetes to open.

**Its log.** The rows of its writes stay in the memory of the process (`DemoActionLog`, the newest 500) and never enter the
database: that table is append-only and keeps its newest rows, and the demo's would push real ones out.

**What it never does**: open a socket or resolve a name (`DemoOpensNoSocketTest` replaces the process's sockets and its resolver, with
a control that shows that they are caught; `DemoSourcesTest` reads the sources), ask for the local network, read or write the vault,
or change what is known of another cluster. It proves nothing about TLS, certificates or apid: a check of those needs a
real cluster.

### Look: the sibling contract

poctos and pock8s come from the same developer and must read so. pock8s keeps its look; poctos differs where the
difference says something, and nowhere else.

**Shared, kept the same in both apps:**

- The mark: dark tile, a container in the app's own colour, ink glyph and the green dot of a healthy node, built the
  same way (`branding/`).
- Type: Atkinson Hyperlegible Next for text and the same type scale, size and line height in sp: display 28/34,
  headline 24/30 and 22/28, title 20/26, 16/22 and 14/20, body 16/24, 15/22 and 13/18, label 14/20, 13/18 and 12/16.
  A monospace face for everything a machine names.
- The status vocabulary: the six states of `HealthState`, the same glyphs, words and colours, never colour alone.
- Structure: a dock with the home button on phones, a rail and a breadcrumb on wide windows, the title with its
  actions at the top of a screen, rows of name, second line and status.
- Tablets: a list is a table where it has the room, with a header whose names sort, a chevron on the sorted
  column and its state said; a phone's rows get a **Sort** control instead. A detail reads in two columns on a wide
  window: what the object is beside what it holds. The open item is marked in the list beside it.
- Spacing: a 4 dp grid; a screen inset of 20 dp between the window's edge and titles, rows and sections
  (`Dimensions.ScreenInset`); 48 dp touch targets at every size, for rows of text that are lower by default with Large in the
  setting Rows and keys, whose names, values, default and wording are the same in both apps; the dock 64 dp high, the rail
  88 dp wide, the breadcrumb 56 dp high, the two heights at least, as they grow at a large font size.
- The lock screen's layout and wording.

**poctos's own, on purpose:**

- Petrol as the accent (`accent` = `00687A` light, `56C7D9` dark), used sparingly. It marks the edge and the tint of
  the primary button and of a log's button back to the newest line, a selected row, tile or context, a switched-on
  chip, a ticked checkbox, the focus ring, a field with the focus, the cursor and selected text, the matches of a
  log's filter, and progress. Text actions, links, **Show all** and the memory bar are ink. Nothing that shows a state
  takes petrol, so the other colours on a screen are the states of its machines. pock8s has Kubernetes blue in the
  same places (`2B55CC` light, `8FA8FF` dark), on its `main` since 20 December 2026. The greys without a tint (canvas
  `191919` dark, `F2F2F2` light) are shared with it.
- Android's start screen and the window before the first frame have that canvas too, light or dark as the system is, with the
  icons of the system bars to match (`Theme.Poctos.Main`). The scanner keeps the plain dark theme.
- Squared forms: radii of 2 dp (marks), 4 dp (controls) and 8 dp (cards, sheets), where pock8s is rounder (8 to 14 dp
  and pills).
- Actions told apart by form, not by colour: a primary action is a petrol edge with a faint petrol tint and a semibold
  label (`PrimaryButton`); a secondary one has the `outline` edge (`SecondaryButton`); an action inside a row is a
  smaller outlined slab (`RowAction`); a stand-alone text action (Manage, About, Show all, Start over, Cancel in
  a dialog, Sort on the member rows) is underlined (`TextAction`), and nothing else is. Removing a cluster is the one
  filled button, in the failed colour (`DestructiveButton`).
- A visible focus ring for keyboard and switch access: 2 dp of petrol, 4 dp outside the control (`Modifier.focusRing`).
- Under a pointer a row or a button has a faint tint of ink (`Modifier.hoverTint` and Material's own), and an icon-only
  button shows its description as a tooltip ("Keys and pointer").
- The monospace face is JetBrains Mono Nerd Font Mono, built without ligatures and with the slashed zero by
  `ui-kit/tools/mono_font.py`, so logs, prompts and TUIs draw their box drawing, powerline and icon glyphs.
  pock8s still uses Atkinson Hyperlegible Mono; the mono face becomes shared when pock8s takes the same font.

**Every number that differs, and why.** Nothing else may differ; `SiblingContractTest` asserts the shared numbers
above (taken from pock8s `main` at 09eb51d) and each difference below, the tablet layouts' in `TabletLayoutTest`
(feature-machines), so neither a drift nor a new difference goes unnoticed. The tablet rows compare with pock8s `main`
at ab9df73.

| What | poctos | pock8s | Why |
| --- | --- | --- | --- |
| Accent | petrol: `00687A` light, `56C7D9` dark | Kubernetes blue: `2B55CC` light, `8FA8FF` dark | each app has one hue of its own, and they are told apart by it |
| Radii | 2, 4, 8 dp | 8 to 14 dp and pills | squared forms tell the apps apart beside the hue |
| List row minimum | 72 dp (`Dimensions.ListRowMinHeight`) | 64 dp on Home | a poctos row holds three lines: name, address and version, status |
| Least height of a log line, Compact | that of its text, about 20 dp | a little higher | poctos's log stays the page it was; with Large it is 48 dp in both |
| Mono sizes | `mono` 14/22, `monoSmall` 12/18, `code` 14/20, `command` 16/24 sp | 15/22, 13/18, 15/20, 17/24 sp | JetBrains Mono has a larger x-height than Atkinson Hyperlegible Mono, so one sp less gives the same visual size. Temporary: shared again when pock8s takes the same face |
| `fingerprint` style | 13/20 sp | none | pock8s shows no CA fingerprint |
| Focus ring | 2 dp of petrol, 4 dp outside the control | none of its own | Material's focus tint is too faint to see |
| Action forms | told apart by form (above) | Material's filled, outlined and text buttons, the filled ones in blue, the text ones underlined ink | a rank that is said by form needs no colour to be read |
| `terminal` style | 12 sp on a whole-pixel cell | none | box drawing and TUIs in logs need cells that meet without seams |
| When a list is a table | by the list's own width: 520 dp for the table, 840 dp for every column, both times the font scale | by the window size class and whether the detail pane is open | poctos's list beside a machine is narrower than pock8s's (38 % against 58 %); four columns at 450 dp broke every hostname, and so did a table at twice the font size |
| When a detail has two columns | from 640 dp of its own, times the font scale | from 840 dp of its own | poctos's parts are short; on a 1280 dp tablet the machine beside the list has about 740 dp, so 840 dp would never show the columns |
| Table rows | at least 48 dp, growing with their content | 48 dp | a node's failure and a status reason wrap in their cell, and the text grows with the font size |
| Sorted header | ink and semibold, with the chevron | violet, with the chevron | petrol marks what is selected; the chevron says the sort |
| Two targets per row | none: a row opens its machine | body drills, info zone opens the detail | a machine has nothing to drill into |
| Refresh key | Ctrl+R | none | a machine's state is what the app is opened for; a bare letter beside Reboot would be too easy |
| Command key | Ctrl alone | Ctrl or Command | Android keeps the Meta key for itself, its shortcut overview among others |
| Esc | closes the top sheet, then goes back | goes back | a sheet left open over the screen before |
| Keys while a sheet is open | Esc alone | not limited | a write's confirmation may be open |
| Where a cluster is added | one place on a screen (above, "Routes") | in the title of Home and in the rail | two ways to one thing side by side said nothing |
| Add in the rail | the plus with its words under it | the plus | it is the only way on a wide window |
| A setting in a title ("Every 30 s") | `SettingToggle`: an empty box and a muted label while off, the switched-on chip while on | none | off, it must weigh less than the title |
| Tooltip | on icon-only buttons | none | a pointer has no other way to the name |
| Arrow keys in a list | move between the rows and stop at the ends | none | a keyboard walks a table row by row; Tab alone also stops at every **Show all** |

**How the side-by-side check is made.** Before a change of either app's look is merged, the goldens of the same
screens are put next to each other, poctos beside pock8s, at the same size and theme: Home (`home`), a list (poctos
`members`, pock8s its resource list), a detail (`machine`, pock8s its detail screen) and the lock (`lock`), each at
compact and expanded width in light and dark, and Home and the lock at twice the font size. For the tablet layouts
also the list at medium width (`members`, pock8s `list-pods`) and the list beside its detail (`members-and-machine`,
pock8s `list-pods-detail`), medium and expanded. The pairs are composed
from both repositories' `screenshots/` folders, not kept in either. What to look for: the same structure, inset, row
rhythm, type sizes and status marks, and a difference only where the table above has one.

The two websites keep the same contract: one layout and one stylesheet, byte for byte (`site/README.md`, "Shared with
other sites"); only `site/assets/css/tokens.css` differs, and it takes its values from `PoctosColors`.

**Contrast.** Measured with the WCAG 2 formula on the tokens of `PoctosColors`, the lowest ratio of each pair over
canvas, surface and raised; a tint is composited over its ground first. `PoctosColorsContrastTest` asserts the
rows that need a ratio, so a token change that breaks one fails the build. Its list is kept by hand: a pair that is drawn
and not listed there is not measured. Text needs 4.5:1, a control's boundary, a state
mark and the focus ring 3:1 (WCAG 1.4.3, 1.4.11).

| Pair | Needs | Dark | True black | Light |
| --- | --- | --- | --- | --- |
| Body text, text actions and links on canvas, surface, raised | 4.5 | 12.09 | 15.57 | 15.38 |
| Muted text (second lines, labels) | 4.5 | 5.97 | 7.69 | 5.97 |
| Control edge `outline` (secondary, row action, chips, fields) | 3.0 | 3.38 | 4.36 | 3.20 |
| Petrol as text (the label of a field with the focus) | 4.5 | 7.32 | 9.42 | 5.75 |
| Petrol as a mark (focus ring, selected edge, progress) | 3.0 | 7.32 | 9.42 | 5.75 |
| Primary label on its tint | 4.5 | 8.30 | 11.03 | 12.56 |
| Primary edge on its tint | 3.0 | 5.02 | 6.68 | 4.69 |
| Status colour as glyph | 3.0 | 4.75 | 6.12 | 4.72 |
| Status colour as text | 4.5 | 4.75 | 6.12 | 4.72 |
| Text on a selected row or rail tile | 4.5 | 9.13 | 12.04 | 13.54 |
| Muted text on a selected member row | 4.5 | 5.48 | 7.18 | 5.25 |
| Selected edge and status glyphs on a selection | 3.0 | 3.59 | 4.74 | 4.15 |
| Text on a selected chip | 4.5 | 7.30 | 9.62 | 12.03 |
| Petrol edge of a selected chip on its tint | 3.0 | 5.32 | 7.02 | 4.49 |
| Check mark on a checked box | 3.0 | 8.00 | 8.00 | 6.43 |
| Label on the failed (destructive) fill | 4.5 | 5.75 | 5.75 | 5.60 |
| Escaped characters on their tint, also on a selected row or rail tile | 4.5 | 5.33 | 5.76 | 10.10 |
| Text on a match of the log filter (on canvas) | 4.5 | 7.20 | 9.34 | 9.47 |
| Selected text in a field | 4.5 | 5.73 | 7.22 | 9.00 |
| Selection tint against its neighbour (the edge carries the state) | info | 1.32 | 1.29 | 1.14 |
| Primary tint against its ground (the edge carries the boundary) | info | 1.45 | 1.41 | 1.23 |
| Divider `line` on canvas (decorative) | info | 1.61 | 1.59 | 1.32 |

The tints carry no state alone: a selected row has a petrol bar at its start, a selected rail tile a 2 dp petrol edge, a
primary button its petrol edge, a checked box its mark. Disabled controls are exempt and drawn at 38 % of the text
colour.

Never draw the `outline` edge on a selection: on a selected row it falls to 2.82:1 in light (dark keeps 3.10:1, true black 4.07:1).
A selected chip or context choice takes the accent for its edge instead, and no selected row holds an outlined
control.

**Large font.** Every size is in sp, and every screen is usable at twice the font size on a 320 dp phone:

- A title moves below its actions (`TitleWithActions`), a row's action below the row's text (`ActionBesideOrBelow`).
- Names (hostnames, service names, etcd members, contexts, endpoints) wrap to three lines (`NAME_LINES`) instead of
  being cut. Second lines (an address, a version line, a status reason) keep one line at the normal size and wrap
  to three from 1.3 times the size up (`detailLines()`). A machine type or a service state goes below a name that
  leaves it no room.
- An overlay's content scrolls under its title, so a sheet's buttons can always be reached; its buttons wrap. What the sheet of
  a write says, the hostname to type first of all, has no line limit.
- A failure that stands for a screen or a section is shown whole. In a member row it folds to two lines with
  **Show all**, and so do, after a few lines, an unmet condition, an error of etcd, the sentences of a write's progress and a
  failure of the import. The button says for a screen reader what it belongs to and offers to expand or collapse.
- A text that is cut for its place on the screen, as a long part of a disk's or a mount's line, is said whole.
- Icons, status glyphs, role markers and the row spinner grow with their text (`scaledLikeText`); the icon of a 48 dp button up
  to 40 dp.
- The CA fingerprint is one text: two halves of eight groups, broken into quarters and pairs rather than inside a
  group, and copied as the fingerprint string.

`UntrustedText` reports whether its line limit cut it, and the tests assert that the names they render are whole
(`assertWhole`). Goldens at twice the size on a 320 dp phone: `home-large-font`, `home-managing-large-font`,
`home-removal-large-font`,
`home-empty-large-font`, `lock-large-font`, `add-contexts-large-font`, `add-review-narrow-large-font`,
`context-chrome`, `cluster-chrome` and `write-confirmation-long-hostname` (each `large-font`),
`settings` and `logs-large-rows` (each `large-font`), `members-large-font`, `members-failed-large-font`,
`machine-large-font`, `machine-long-hostname-large-font`; on wider windows `members-wide-large-font` and
`machine-wide-large-font` (medium and expanded).

## Architecture

### Layers

The dependency rule of pock8s, enforced by `checkModuleDependencies`: features and adapters depend on `domain`,
never on each other; only `data-talos` and `data-talos-writes` know `talos-kmp`, and its fake and its protocol types only
in their tests; `data-demo` depends on `domain` alone; `domain-testing` reaches no build of the app, only tests.

### Ports

| Port | Adapter |
| --- | --- |
| `ClusterRepository` | `SqlClusterRepository` (`data-db`) |
| `CredentialVault` | `KeystoreCredentialVault` (`data-vault`) |
| `LocalDatabase` | `SqlLocalDatabase` (`data-db`) on `KeyedDatabaseFiles` (`app-android`): opens, deletes and reports the database as a whole |
| `TalosconfigReader` | `TalosconfigImport` (`data-talos`) |
| `ClusterSessionFactory` | `TalosSessionFactory` (`data-talos`), behind `DemoSessionFactory` (`data-demo`), which answers for the demo cluster alone |
| `DemoCluster` | `DemoClusterRow` (`data-demo`) |
| `LocalNetworkAccess` | `AndroidLocalNetworkAccess` (`app-android`) |
| `Pock8sApp` | `AndroidPock8sApp` (`app-android`): which pock8s the device has, and the one intent to it |
| `CertificateDates` | `TalosCertificateDates` (`data-talos`): the end date of a PEM certificate, for the CA's warning |
| `MachineWrites` (on `ClusterSession`) | `TalosMachineWrites` (`data-talos-writes`, the write channel, which `data-talos` wires into each session): reboot and shutdown, each for a `WriteTicket` |
| `ActionLog` | `SqlActionLog` (`data-db`), behind `DemoActionLog` (`data-demo`), which keeps the demo cluster's rows in memory |
| `ReauthPrompt`, `ReauthProofVerifier` | `KeystoreReauthVerifier` (`data-vault`): the prompt that opens a write window |
| `AppSettingsStore` | `FileAppSettingsStore` (`app-android`): the app's settings in a properties file, see "The app's settings" |
| `IdGenerator`, `Clock` | `AppGraph` |

### Sessions

`DefaultClusterSessions` opens at most three sessions, evicting the least recently used one. Opening one checks the
local network permission for every endpoint first, then builds the session with a lazy identity loader, so the
vault is read only when a session is built. A session is pull-based: every read is one apid call with a 10 s timeout.

The ViewModels belong to the activity and outlive a lock, so the screens run their loads through `WhileUnlocked`: the
calls and what the answers write into a screen's state are work of the unlocked period. A lock (`LockApp`, through
`disposeAll`) first cancels all of that work, within the call and before anything else: every call in flight is
cancelled in the gateway, and its caller never resumes, so an answer that comes later reaches no screen, and the
failure that a closed client would give a call that still ran is never shown. The load use cases also drop an answer
for a caller that was cancelled, whatever the gateway does. Only then are the sessions closed, which closes their
connections and lets go of the decrypted key, and new ones are refused until the unlock; while locked, and in a new
process before the first unlock, no work starts. An unlock that a lock overtook during the prompt leaves the sessions
closed, and a lock closes a prompt that is still open (pock8s's). `revision` moves on unlock and on a granted permission, and every screen loads again by itself.

The import's work is of the unlocked period too. A file from the picker is opened only once the app is unlocked, and
what it gave reaches the import only inside `WhileUnlocked` ("Picked files"). A lock that cancels the import stores each context
whole or not at all: its key goes into the vault and its row into the database without a cancellation between them,
and the contexts after it are not started.

**No key without its cluster**. The vault and the database share no transaction. `ClusterStore`, the only code
that puts a key into the vault, takes the row and then the key back when anything fails after the put, exceptions and
errors included. The key goes only once there is no row, since a row keeps its key: a database that refuses the
removal and still reads can say so, and one that does not read leaves both as they are. What it did not take back (for
that reason, or because the process ended between the two or the vault file could not be written again)
is looked at after the next unlock: `AppLock.onUnlocked` runs `ClusterStore.removeLeftBehind`, which deletes every cluster
identity in the vault that no stored cluster names. A database that cannot be read deletes nothing. Both hold one lock,
so the sweep never meets an import between its halves; that needs one store for the app (`ClusterStoreWiringTest`).

### Transport

talos-kmp speaks gRPC over HTTP/2 to apid on port 50000 with mutual TLS 1.3: the client certificate and key of the
context, and the context's CA as the only trust anchor. Bouncy Castle's JSSE does the handshake because Android's
Conscrypt has no Ed25519. Endpoints and nodes are routed as talosctl does: the request goes to an endpoint, the
`node` metadata selects the machine. Every `TalosException` maps to one `TalosFailure` in `data-talos`; server
messages are capped at 300 characters and shown as untrusted text.

TLS 1.3 alone: the client offers no other version and only the three TLS 1.3 cipher suites of Go's TLS, which apid
uses. An endpoint that speaks only TLS 1.2 or older, which is never apid but a proxy or load balancer that ends TLS,
a firewall that inspects TLS (some company and hotel networks) or another service, is
`TalosFailure.TlsVersionUnsupported`, not `Unreachable`: something answered, asking again fails the same way until
the endpoint or the network changes, and the screens show it as failed, not unknown. With several endpoints the call
moves on to the next one first; the failure stands when none answered, and says whether every endpoint refused for
the TLS version. The machine screen stops polling only then, see "Refresh". The TLS 1.3-only client comes
with talos-kmp v0.2.0, which poctos 0.1.1 is built against; 0.1.1 still shows the failure as `Unreachable`.
talos-kmp v0.1.1, which poctos 0.1.0 was built against, offered TLS 1.2 too, and the app no longer compiles against
it.

### Omni and proxy endpoints

Since 0.5, with talos-kmp v0.4.0.

**Omni is refused with one reason.** A context of an Omni talosconfig has no CA, certificate or key: it names Omni's
URL, signs requests with a SideroV1 key that a browser login to Omni registered (`auth.siderov1`), and names the
`cluster` Omni routes to; Omni's endpoint has a certificate of the public web PKI. poctos would need a SideroV1 signer,
a key made and kept on the phone, a browser login to register it, and trust in the system CAs for that endpoint, a
second trust model beside "the talosconfig's CA is the only anchor". So the reader (`TalosconfigImport`) refuses such
a context for its sign-in alone, from talos-kmp's `TalosContext.signIn` and `cluster`: `SIDERO_V1` is
`ImportIssue.SIGNS_IN_THROUGH_OMNI`, `BASIC` and `OTHER` are `UNSUPPORTED_SIGN_IN`, and no sign-in of its own with a
`cluster` is `ROUTES_THROUGH_OMNI` (such a context may hold a client certificate, but it names a cluster
that only Omni's proxy routes to, and poctos connects to the machines directly). That one issue replaces every
other, so the user sees the reason, not "no CA, no certificate, no key", and the preview carries no CA, certificate or
credentials of it. The text asks for a talosconfig with a client certificate and does not use Omni's term for one.
The other contexts of the file import as usual. talos-kmp keeps only the kind of `auth`; the identity and a
password never reach poctos. Signing in through Omni is under "After 1.0 or never".

**Proxies that pass TCP through work.** A load balancer, port forward or virtual IP in front of the nodes carries the
mutual TLS to apid unchanged; apid's certificate must name the address dialled. Talos puts the node's addresses and
`machine.certSANs` into it. A certificate of the cluster's CA that does not name the host is
`TalosException.ServerNameMismatch` in talos-kmp, `TalosFailure.ServerNameMismatch` here (`host`, the certificate's
names, at most 16 and each cut at 253 characters, and `everyEndpoint` as for the TLS version): its own sentence names
the host, says to add it to `machine.certSANs` without a reboot, and lists the names as untrusted text. Nothing was
sent; the call moves on to the next endpoint first. On every endpoint it is not connectivity (failed glyph) and
pauses "Every 30 s". Beside an endpoint out of reach (`everyEndpoint` false) it is connectivity: talos-kmp names the
missing name over the endpoint that did not answer, and the machine is just as out of reach, so a reboot behind it is
followed as out of reach, the departure counts for etcd, and the health is unknown, not failed. A proxy that ends TLS cannot work; that stays `TlsVersionUnsupported` or `Unreachable`.

**An endpoint written as a URL is dialled as `talosctl` dials it**: `https://host` at 443, `https://host:port`
at its port, a plain `host` at 50000. talos-kmp 0.3.1, which poctos 0.3.0 and older are built on, dialled `https://host`
at 50000. The domain reads endpoints as the library does in `EndpointAddress`, a copy pinned to `TalosEndpoint.parse`
by data-talos's `EndpointAddressTest`; the write fence (`ConfirmedServer`) compares these addresses, so a stored
`https://host` admits an attempt at `host:443` and no longer one at `host:50000`. The same-server rule compares
their hosts without the port, so `https://host` and `host` stay registrations of one server. The
review shows the address dialled under each URL endpoint, and Home shows a stored URL endpoint as that address, so a
cluster stored when it was dialled at 50000 shows the change. Stored clusters are not rewritten: the guide's upgrade
note says to import the talosconfig again with `https://host:50000` or `host` to keep apid's port.

**A stored endpoint that is no address** (`TalosFailure.InvalidEndpoint`). The import refuses a context with an endpoint that no
host can be (`a..b`, `::::`, `10.0.0.256`) or that the system would dial as another address than is written (`10.1`, or `xn--127-.0.0.1`, which OkHttp decodes to 127.0.0.1), or an `xn--` label that
does not decode; until 0.8.0 it took these. A cluster stored with one keeps its row on Home, with the endpoint as stored, and connects through its other endpoints in
their order: an update must not take away a cluster that works, perhaps during an outage. The session gate with its local network
check, the gateway and the write fence (`ConfirmedServer.of`) read one list, `TalosCluster.usableEndpoints`, so the
wrong endpoint is never dialled, looked up or asked a permission for, and no write is admitted to it. The same-server rule alone
also counts the unusable ones. One kind of name only talos-kmp refuses, an `xn--` label whose text is not in Unicode's composed form
(`xn--e-xbb`), since the domain has no Unicode tables: `TalosSessionFactory` leaves it out without a notice, or names it as
`InvalidEndpoint` when no other endpoint is left. It is never dialled, but it is in `usableEndpoints`, so the local network check
before the session still looks it up and may ask for the permission for it.
The notice above the member list names it. Only when none is usable the
screens say "poctos cannot connect to this cluster: none of its endpoints is a hostname or a full address. Import a corrected
talosconfig, then remove this cluster." and name the first; the vault is not read then, and "Every 30 s" pauses.

**The system proxy is followed.** talos-kmp's client follows Java's default `ProxySelector`, on Android the network's
proxy (a Wi-Fi proxy or the local proxy Android runs for a PAC file), and a SOCKS proxy it names; `talosctl` follows
`HTTPS_PROXY` the same way. An HTTP proxy gets a CONNECT for the endpoint's host and port and nothing else; TLS runs
through the tunnel to apid. A proxy that asks for credentials or refuses the tunnel makes the endpoint unreachable.
The guide's security page says so.

## Security model

pock8s's model, minus what does not apply to a Talos browser that is read-only but for two writes:

| Threat | Control |
| --- | --- |
| Lost or stolen device | Vault encrypted with AES-256-GCM; the key sits in the Android Keystore (StrongBox or TEE; software only in debuggable builds) and needs strong biometrics or the device credential for every unlock, through BiometricPrompt with a `CryptoObject`. The database is encrypted with SQLCipher |
| Unlocked phone in other hands | App lock on every new process, on screen off and device lock, and after 60 seconds in the background on the monotonic clock. On Android 14 and newer Android freezes a cached app about 10 seconds after it is cached (an app is cached at once when the user moves on to another app, about 60 seconds after the user goes to the home screen, so it froze after 70 to 79 seconds there; measured on the Android 17 emulator, on 10 December 2026): a frozen app runs no timer, and its screen-off broadcast is held until it returns. Those locks then take effect on the return, before the first frame when the 60 seconds have passed (the timer's overdue message runs first, and the check on return uses the clock that counts deep sleep), when the device is still locked, and when the device slept while the app was away (`LockTriggers`: `elapsedRealtime` minus `uptimeMillis` grew between the background report and the return; the device suspends only with the screen off). A screen-off while the device stayed awake is not seen there: one too short for a suspend, or one while another app holds a wakelock (music, navigation, a call, a hotspot, sometimes charging), which keeps the CPU awake for minutes while the freezer holds the broadcast; say music playing, the screen off for 40 seconds and the app opened at 50 seconds. The held broadcast then locks a frame or so after the first draw, a race no permission-free API closes (`isInteractive` is true at both ends, the broadcast is not sticky, the screen's history needs `PACKAGE_USAGE_STATS`). A held broadcast that arrives with the screen on again while the app is not unlocked is stale and adds no lock, so it does not make the unlock the return's lock prompted for discard itself; an unlocked app locks on every screen-off. Until the lock, the vault's content key and the sessions' clients, which hold the decrypted client keys, stay in the frozen process's memory; reading them needs root or a debugger, and release builds are not debuggable. Whether that memory is in the threat model is a discussion point for after 1.0 ("Open questions"). A lock cancels every request in flight before it closes the sessions; nothing a request answers after the lock reaches a screen. An unlock waits for the last lock's cleanup |
| A key that can do too much | `os:reader` recommended at the first step; admin and operator certificates warned in the review. With such a key, a write still needs a write window opened by a fresh authentication, a confirmation per write and the right role ("Writes") |
| A write by mistake, twice, or in other hands | Every cluster counts as production: 10-minute window per cluster, closed on background and lock; a confirmation that names cluster, machine and consequence, answered by typing the hostname; a single-use ticket checked when the gateway sends; never a retry; an unknown outcome said as such; every write logged before and after the call |
| Man in the middle | Mutual TLS 1.3, the talosconfig's CA as the only trust anchor; no system CA, no user CA, no trust-on-first-use, no "continue anyway". The server certificate must name the address dialled. The system proxy is followed and sees only a CONNECT for the endpoint's host and port. An Omni context, which would need the web PKI, is refused at the import |
| Shoulder surfing and screenshots | `FLAG_SECURE` on every window; the recents preview is blank |
| Secrets in logs | Lines are never saved or logged, and kept in memory only while their route is on the stack; copies are flagged sensitive and cleared after 60 seconds or on lock, only while the clipboard still holds the app's clip; a clear that falls due while poctos cannot look at the clipboard runs at the window's next focus, or as the screen goes off while poctos is in front ("Clipboard") |
| The talosconfig itself | Read once into memory; the clipboard is cleared after a paste; never stored whole, never in saved state, forgotten on lock. A picked file is read after the unlock, bounded, and its bytes zeroed ("Picked files"). A scanned QR code is decoded on the device, no frame is stored and each frame's copy and ZXing's byte copies are zeroed; the scan reaches the import only while unlocked ("QR import"). The code on the other screen is the key: the guide says to put only a read-only key in one, never to show it where others or a camera can see it, and to close it at once |
| Cloud and device backups | Android backup and device transfer excluded for all app data |
| Malicious app on the device | Only the launcher activity is exported, with an empty task affinity. The QR scanner is not exported and hands its text over in memory, never in an intent. CameraX adds a service, `androidx.camera.core.impl.MetadataHolderService`, disabled and not exported: it only carries CameraX's default configuration as metadata. One intent carries something of a cluster to another app, on a tap: to pock8s, whose signer is checked before every send, with the address of the cluster's Kubernetes API and nothing else ("Open in pock8s"). The five links of About hand a fixed https address to the browser, on a tap, and nothing else ("About and its links"). Overlays of other apps hidden on API 31+, obscured taps rejected on the lock screen. Cleartext refused by the network security config |
| Hostile content from a machine | Hostnames, messages and alarms drawn as text through `UntrustedText`, never as markup, with a length cap. The Kubernetes address a machine names is read as a host and a port against an allow-list of characters before it is shown or handed to pock8s |
| Data at rest | The database holds cluster metadata (name, endpoints, nodes, CA, roles, certificate expiry, key type) and the action log of writes. No key, no machine data |
| Privacy | No analytics, no crash upload, no account; the app itself makes no request to a website, its links open in the browser with nothing sent along, one of them the privacy policy; release builds strip `android.util.Log` |
| Supply chain | Gradle dependency verification with SHA-256 for every artifact, talos-kmp included; actions pinned by SHA |

Android 17's local network permission is asked, with an explanation, before the first connection to a host on the
LAN; a refusal shows "Grant access" or "Open settings" in place of the content.

### About and its links

`About` shows, in this order: the name with the version of the installed package (`PackageInfo.versionName`, never typed),
what poctos is, the warning that it can reboot and shut down real machines and comes without warranty, why it exists with
the thanks to the makers of Talos Linux and the line that poctos is unofficial, the library talos-kmp, who makes poctos, five
links, and **Licences**. The text is the same on the website (`site/content/about.md`, without the version and the row of the
licences). The warning also stands on the website's front page and in the README, the line that poctos is unofficial in
the footer of every page of the website and in the README. The website has both only in `site/hugo.yaml`.
The warning ends with the two sentences that poctos is provided as is. They also stand at the top of the app's licences, at
the foot of `SECURITY.md` and on the website's security and licences pages.
`AboutTextTest` compares what the screen draws with these files, word for word, so none can change alone.

The links are poctos's first way out to the web. What they may do:

- **Fixed addresses.** `WebLink` is an enum of five: `https://poctos.johanneskueber.com`,
  `https://poctos.johanneskueber.com/privacy/`, `https://github.com/johnnycube/poctos`,
  `https://github.com/johnnycube/talos-kmp` and `https://johanneskueber.com`. The
  port `WebBrowser` takes a `WebLink` and no string, so nothing from a machine, a talosconfig or a saved state can be
  opened. `OpenWebLinkTest` pins the list; a sixth address is a decision. `WebLinkArchitectureTest` reads the
  Kotlin and Java main code for a list of words that open or request an address, for the four files that may start an
  activity, and for addresses of the author or GitHub. It is a word list, not a proof: a way under a name it lacks is
  left to review.
- **The privacy policy** is one of them, because the app itself has to lead to it: Google Play asks for that, and somebody
  who has the app must not have to look for it.
- **Shown first.** Each row shows the whole address but for `https://`. The address is a link in the text, which a screen
  reader calls one; a touch counts on the whole row, and the keyboard reaches each link.
- **Nothing sent along.** `AndroidWebBrowser` starts `ACTION_VIEW` with `BROWSABLE`, the address and
  `FLAG_ACTIVITY_NEW_TASK`: no extra, no referrer, no query, no result asked for. Android itself can tell the app it
  starts which app asked (`Activity.getReferrer`); poctos cannot prevent that and adds nothing to it. The app that opens is the user's
  browser, or the app the user lets open such addresses. poctos requests nothing from these sites, and needs no
  permission and no `<queries>` entry, since it does not look for a browser first.
- **Not opened**, because no app takes the address or Android refuses the start: the screen says under the link that the
  address could not be opened, in a polite live region, until a link opens or the screen is left.
- **One tap, one start.** The screen takes touches until the browser is in front, so a further tap within a second of one
  that opened an address does nothing (`AboutViewModel`). A later tap opens again.
- **Leaving the app is leaving the app.** A link opens only while poctos is unlocked (`OpenWebLink`), and nothing holds the
  lock off for it. When the browser covers poctos, poctos is stopped: that closes every write window, and the 60 seconds
  count (`AndroidWebBrowserTest`). In split screen poctos stays visible and is not stopped, as beside any other app: a
  write window stays open until its 10 minutes are up or the app locks, the 60 seconds do not start, and the screen going
  off or the device's lock still locks. A sensitive copy keeps its clear in both. About sits behind the lock like every
  other route; the lock screen shows nothing of it.

### Clipboard

pock8s's rule, which the apps share, ported with its code and tests (`app-android/.../clipboard`). Every
copy goes through `SensitiveClipboard`: the copy buttons through `LocalTextCopier`, which say per button whether the
text may hold a secret (`rememberCopyText`, `rememberCopySensitiveText`), and what Compose copies by itself (a text
field's copy and cut, a selection) through `LocalClipboard`, as sensitive. A sensitive clip is flagged, which hides it
from the clipboard preview and asks keyboards to keep it out of their history, and taken off the clipboard 60 seconds
later and on every lock, but only while the clipboard still holds that very clip: the app knows its clip by a random marker in the clip's description,
never by its text or a fixed label, so a later copy, in poctos or elsewhere, is never cleared. Android lets only the app
whose window has focus read the clipboard, the clip's description included (writing and clearing need no focus), and
the app clears only its own copy, so a clear due while the app is in the background, frozen there (Android 14 and
newer), behind the system's prompt or with the screen off, when the app cannot see whether the clip is still its own,
is remembered and runs when the window gets focus again, first, also while the app is locked (the lock screen asks
for its prompt only once its window has that focus, or at a resume while the view has it, since Android can hand a gain
of the focus quickly followed by its loss to a busy main thread as the loss alone, and never while the screen is off
or the device's lock screen shows: `AppLock`'s `canPrompt`, `screenOnAndDeviceUnlocked`, pock8s's, so the lock's one
prompt is kept for the return; a lock closes a prompt still open, and the prompt's close, for any reason, tries a due
clear again, with a read: `LockGate`, `SensitiveClipboard.retryDueClear`):
`MainActivity.onWindowFocusChanged` calls it, not a composition (which sees no focus change while the activity is
stopped and misses one lost and regained between two frames), and the 60 seconds are compared on `elapsedRealtime` at
that focus, since the timer of a frozen app has not run; a focus before the mark starts the timer again with the time
left, since its delay counts uptime, which stops while the device sleeps. A clear at the lock that Android refuses is
due the same way, with one exception: the screen going off while the app's window had focus. While it has focus the
app hears of every change of the clipboard (`ClipboardPort.onChanged`) and forgets its clip at another app's, so its
clip is known to be its own from a copy or a read with focus until the window loses focus with the device interactive
(another window, a screen saver, the notification shade or the system's prompt, beside the app in split screen too;
poctos has no menus or dialogs in windows of their own) or the app goes to the background (`ProcessLifecycleOwner`'s
stop, `SensitiveClipboard.onBackground`, for a focus loss that never comes; registered by the application, since a
finished activity's composition is gone before the stop arrives; a screen-off with the app in front clears before it). A
focus lost with the device not interactive is the screen going off (Android stops being interactive before the keyguard
takes the focus); then, at the screen-off broadcast (`LockTriggers`, inside the broadcast, before the lock), at the lock
and when the time is up, a clip known to be the app's is cleared without a read (`clearPrimaryClip` needs no focus)
while the device is still not interactive. A screen-off held while the app was frozen arrives with the screen on and
clears nothing. If the app was not in front when the screen went off, its clear waits for the focus as before. Until then the
copy stays on the clipboard; the app cannot promise more, and a keyboard's own clipboard history is outside its reach. A new process
adopts a flagged clip of an ended one by the marker key and the copy time on the monotonic clock, and clears it when
its 60 seconds are up. A plain copy is never cleared. Today every copy is sensitive: the log viewer's buttons, and what the user selects and
copies (the `talosctl` command and the CA fingerprint of the import, the log's filter field, the text of the log line
sheet). What Compose copies by
itself cannot be told apart, so the app root wraps `LocalClipboard` for every screen and every `Overlay`. A platform
window (dialog, popup, menu) gets the platform clipboard back from Compose, so selectable or editable text there sits
inside `GuardedClipboard` (`ui-kit`); poctos has no such window today. A notice that says when a copy is cleared (the
log's) follows `TextCopier.sensitiveCopyHeld`, a state, since the lock removes the screens an event would need, and goes
when it turns false: the copy cleared or replaced, or the app locked.

A clip Android refuses, in practice only one too large for its Binder transaction, is an answer and not a crash
(`ClipboardPort.put` and `TextCopier.copy` give false, as pock8s's port does; `AndroidClipboardTest`). The clipboard is
as it was then, so an earlier sensitive copy on it stays held and keeps its clear (`SensitiveClipboardTest`), and the log
says in the notice's place that nothing was copied, for the same ten seconds at most (longer where the accessibility
settings ask for it) and not past a lock. The log's
200,000 characters stay well below the limit, so this is a guard. No source of `app/clipboard` may name a way to log or
send a text (`ClipboardArchitectureTest`, with the scanner's rules). A refused copy that Compose makes by itself (a selection) ends without a crash and without a word: nothing on
screen answers for it.

Every copy, plain or sensitive, loses DEL, the C1 controls and every C0 control except tab and line feed, so an escape
sequence or a carriage return from a log line cannot act in the terminal it is pasted into (`pasteSafe` in `ui-kit`,
ported from pock8s); a CR LF becomes a line feed and a lone CR a space, so the words around it stay apart.
Compose's own copies also lose the invisible marks `UntrustedText` draws around a value (`withoutRenderMarks`): poctos
draws U+2068 and U+2069 around it and U+200B where a host may wrap, and the function takes U+2066 to U+2069, U+200B
and U+2060, pock8s's set. In drawn text they can only be the renderer's, because `UntrustedString` draws the same
characters from a machine as `‹U+XXXX›` markers. The log line sheet is selectable text drawn by `UntrustedText`, and
its copies come out without the marks (`LineSheetCopyTest`).

The menu of a selection or a text field offers Copy and Select all, in a field also Cut and Paste, and no other app:
Compose's smart selection is off (`ComposeFoundationFlags.isSmartSelectionEnabled`, set in `PoctosApplication` before
the first composition), which removes the `ACTION_PROCESS_TEXT` items (Translate and the like) and the
`TextClassifier` actions and stops sending long-pressed text to the classifier, as
in pock8s.

## Writes

Since 0.6 poctos can change a machine in two ways: reboot and shut it down. Everything else stays read-only.

The rules:

- poctos 1.0 has two writes: reboot and shutdown of one machine. No upgrade, no reset, no applying or patching a
  machine config, no etcd operations, no bootstrap.
- Every cluster counts as production. That is a rule for the friction, not a claim that poctos is fit for production: a write
  asks for the same window and the same typed hostname on every cluster, and no setting asks for less.
- A write is possible only inside a write window of 10 minutes that a fresh authentication opens.

Each of these decisions lives in one place in the code:

| Question | Rule | Where |
| --- | --- | --- |
| One write window per cluster, or one for the app? | Per cluster | `WriteWindow`, keyed by cluster |
| The friction per action | Reboot and shutdown: the full hostname typed, with its domain, as the list shows it | `WriteDecisions.friction` |
| The upgrade | Not in the app in 1.0. It can go badly wrong, and more experience with writes comes first | `MachineAction` has no upgrade; only the write channel compiles against talos-kmp's writes, which have no upgrade in 1.0, and its `TicketCheck` refuses every action but the confirmed one before it leaves |
| A write that takes etcd below quorum, or the only control plane node | Refused, with the reason and nothing to confirm; also when poctos cannot tell. Allowing them after a warning waits for after 1.0 | `EtcdRisk.of` and `EtcdRisk.refused`, in `PlanMachineWrite` and again in `SendMachineWrite` |
| Force, staged upgrade, power cycle | None in 1.0: the library's defaults are sent | `MachineAction` has no such field; `TicketCheck` refuses any write but the library's defaults before it leaves |

Typing the hostname is the only way to confirm a reboot too. Until 0.5.1 its
button was held for a second, and a hold let go just before its second could still send the reboot.

A write gets the strictest friction of every registration of the same server, so a second registration of a cluster, say
a read-only one beside an admin one, can never be a weaker way to write. Two registrations are the same server when they
share the CA fingerprint, the trust anchor of a Talos cluster, or the text of an endpoint's host, usable or not, in any
case, without a trailing dot and whatever the port (`ConfirmedServer.sameServer`; the port does not count, erring
strict, so `https://host` at 443 and `host` at 50000 still pair when their CA bundles differ, such as the same CAs in
another order). The sheet, the window and the send all take it from `WriteDecisions.friction(kind, target, cluster,
registrations)`, with every registration of the repository; the sheet still names the registration the user opened, and
the window is that registration's own. Every cluster counts as production today and every write asks for the typed
hostname, so every registration asks the same and the rule changes nothing yet; it holds the moment a registration can
ask less.

What an upgrade needs when it comes: talos-kmp's `upgrade` with the library's answer timeout of 5 minutes; the
installer image typed or pasted, never guessed, because a machine built from an Image Factory schematic needs its own
installer and a plain `ghcr.io/siderolabs/installer` drops its system extensions, while poctos cannot read the
schematic with `os:reader`; warnings for a downgrade, a skipped minor release, the release that already runs, a tag
without a release, and a repository other than Sidero Labs's or the Image Factory's, where the node installs whatever
the registry serves; the image shown whole above the button; and the release read after the machine is back, with a
warning when it is not the image's.

### What poctos relies on in talos-kmp

talos-kmp (its writes artifact, `TalosWriter.reboot` and `shutdown`, since 0.3.0) gives the app these properties; poctos
relies on them and does not build them again. The library had `upgrade` up to 0.4.2, which poctos never sent;
it comes back after talos-kmp 1.0.

- **One node.** Every write names exactly one node; there is no fan-out.
- **At most once.** The library never repeats a write, and its transport never sends a request twice. It moves on to
  another endpoint only when the request certainly did not leave.
- **Three kinds of result.** `WriteAccepted(actorId)`: the node started the action; accepted is not done. Any
  other `TalosException` but `UnknownOutcome`: the node refused or could not be reached, and nothing happened.
  `TalosException.UnknownOutcome`: the write may or may not have happened (a timeout, a call that broke after the
  request left, any status Talos does not give before it acts).
- **Roles,** as Talos 1.12 to 1.14 and v1.15.0-rc.0 check them: reboot and shutdown need `os:operator` or `os:admin`.
  Another role is `PermissionDenied` before the node does anything.
- **What Talos does.** Reboot stops pods and services and restarts, with no drain and no etcd check. Shutdown cordons
  and drains the Kubernetes node and powers off; only the power button, a BMC or the hypervisor brings it back.
- **No progress stream.** Progress is followed by polling `machineStatus`.

What the library does not know, poctos does: the window, the authentication, the confirmation, the action log, what
the user sees, and never sending a write twice.

### The write window

- Every write needs the cluster's write window open, one window per cluster: a window open for one cluster lets
  no write to another. Outside it the actions are shown but disabled, with "Open a write window to reboot or shut
  down" and **Open write window**.
- A fresh authentication opens it: the system's prompt (a strong biometric or the device credential), shown for this
  purpose at that moment, with the vault key as its `CryptoObject` (`KeystoreReauthVerifier`). It is work of the
  unlocked app, so a lock closes it at once, an answer that came in the same moment uses no key, and nothing about it
  shows after the unlock. The Keystore makes the key usable once per authentication, so an unlock a minute ago does not
  count. The prompt's proof is good once, for this cluster, for 30 seconds.
- It lasts 10 minutes on the monotonic clock that counts deep sleep. The cluster chip shows the time left in place of
  its role marker, and the machine's **Actions** say it in words with **Close write window**. It closes when the time
  is up, when the app goes to the background, when the app locks, when the cluster is removed (`RemoveCluster`), and by
  hand. So a cluster that comes again under the same id, as the demo does, finds none open. It lives in memory only, so
  a new process has none. A window does not open when the app locked or went to the background while the prompt was up,
  or when the cluster is not stored any more (`OpenWriteWindow` asks for its row).
- Closing stops new writes; it does not cancel one already sent. So a write that was confirmed and not yet sent when its
  cluster is removed is refused.

### Before the write

- **What the role allows.** From the organizations of the context's client certificate, read at the import. Reboot
  and shutdown need `os:operator` or `os:admin`; `os:impersonator` does not count. A certificate that allows neither
  gets one line with the reason, "This certificate's role, os:reader, may not reboot or shut down", and no window
  button. A `PermissionDenied` from the
  node anyway is shown in place, as a refused read is.
- **The machine's Actions.** A section of the machine screen, after its logs: the window line, **Reboot** and **Shut
  down**, and the last write to this machine from the action log, with its age and outcome: "Last write to this machine: reboot
  3 min ago, accepted."
- **The node says who it is.** Before the sheet shows anything to confirm, poctos asks the node at the machine's
  address, with that node in the metadata, for its own name and machine type: its `HostnameStatus` and
  `MachineType` resources. The name is the hostname with the node's domain when it has one (`talos-worker-2.lan`), as
  discovery publishes it and the machine list shows it; the Hostname call would answer the short kernel name only,
  and every machine with a DHCP domain would look like another. The two are compared exactly. The screen's machine
  comes from discovery, which the machines publish themselves, and an address can belong to another machine by now: a
  name other than the screen's gets "The node at 10.20.0.22 says it is talos-cp-1, not talos-worker-2", and nothing to
  confirm. A node without a name gets nothing to confirm either, since typing nothing would confirm it; nor does a
  node that cannot be asked, or whose `HostnameStatus` poctos cannot read, with no other name to fall back on. The
  node's type, not discovery's, decides whether etcd is judged, and a type it does not name counts as a control plane
  node.
  The write is sent to the machine as the node described itself, and the node is asked again right before the send
  (see "Sending"). A name with characters beyond printable ASCII is shown as it is, with "compare it letter by
  letter": some of them look like others.
- **The confirmation names everything.** A sheet (the ui-kit `Overlay`) with the cluster's name and role, the
  machine's hostname, address and type, and the action and its consequence in words: "Reboot talos-worker-2
  (10.20.0.22) of homelab. Its pods stop and it restarts; it is usually back in a few minutes." The confirming button names
  the outcome ("Reboot talos-worker-2"), the other one is **Keep running**. Never a bare "OK".
- **etcd's quorum and the only control plane**: refused.
  Before the sheet of a control plane node, `EtcdRisk.of` asks discovery (of that node) for the control plane
  nodes; the etcd status of each of them at once, and of each other one its machine status and the last write the
  action log holds for each of its addresses; and etcd's member list, from the node itself or else from the first
  other control plane node that answers it. It counts as the cluster health does: the voting members are the
  members of the list that are not learners, and a quorum needs `voting / 2 + 1`. A member counts as remaining only
  on its own fresh answer, as a voting member that follows a leader (leader id not 0), on a machine whose stage is
  running, and the node itself never counts. A member that does not answer, has no leader or is a learner does not
  count, so a member that is down already is never counted twice, and a learner neither adds a vote nor makes the
  quorum larger.

  A machine that poctos sent a reboot or a shutdown (accepted, or its outcome unknown) less than 15 minutes ago
  (`EtcdRisk.AWAY_FOR`) does not count either, unless it is seen back, which takes all three: a poll of the
  follower or of this judgement saw it leave after the write started (a stage of leaving or booting, or out of
  reach; `SeenLeaving`, kept in memory for the app's run, so after a restart of the app the node stays away for the
  15 minutes); then its stage is running and it is ready; and its etcd service runs, is healthy, and changed its
  health after the write started, a time after the epoch (Talos reports Go's zero time for a service that has not
  started). Measured on Talos 1.14.7 in docker on 9 December 2026, a node shutting down answers its etcd service
  running and healthy, with its last boot's health change, until it stops, so the departure is the boot evidence:
  talos-kmp offers no boot time, and docker could not show one anyway (a container has the host's), so the order
  measured there is tested with fakes (`EtcdRiskTest`). Every such write counts, not only the newest: an accepted reboot followed by a
  refused one is still under way. Talos answers the call at once and then works through its sequence (see "What
  Talos does" above): a reboot stops the pods and then the services, etcd among them; a shutdown first cordons and
  drains the Kubernetes node. All that time the machine answers, and its etcd votes, as before; only the write says
  it is on its way out. So a
  rolling reboot of the control plane waits until the previous node is back: the second reboot of three right after
  the first is refused, as a second one with a member down is. Past 15 minutes, well after a reboot is "not back
  yet" (10 minutes), a machine still away answers no etcd status, or a stage other than running, which counts it out
  by itself. The time of the etcd service's last health change is the machine's clock, the time of the write the
  phone's: a machine whose clock runs behind looks away for longer, which refuses more, not less; one whose clock
  runs ahead is still held by the departure and the stage.

  The check sees only the writes in this phone's action log, to this cluster: through every entry imported with the
  cluster's CA, which Talos makes per cluster, so a second import of the same cluster counts, and so does an entry
  removed since (the log keeps the CA; only a row from before schema 4 is known by its entry alone). It cannot see a
  reboot from `talosctl` or from another phone; after one of those, wait until the machine is back before the next
  write. The 15 minutes are measured on the phone's wall clock, so a clock that jumps forward ends them early.

  The follower's 15 seconds of "back" (see "After the write") count here too, but only while it counts them: a machine
  it is still watching is not back for etcd either (`SeenLeaving.isSettling`). The judgement counts no 15 seconds of its
  own. What flaps after a boot is Kubernetes' static pods, not etcd, whose service, leader and vote are asked directly, in
  the sheet and again right before the send; and it answers once, so it would have to wait 15 seconds to count them.

  Which member is the node itself: the one its own etcd status names, and the one whose peer or client URLs carry
  one of its addresses, from discovery or the one dialled (`EtcdMember.of`). Talos names a member by the machine's
  short hostname, which discovery shows with its domain, and a renamed machine's etcd keeps its old name until it
  restarts, so the name is only the fallback when no member's URLs carry an address: the one member named like the
  hostname up to its first dot. When neither its own status nor the list names one member, the node's member is not
  known for certain and the write is refused as unreadable: the node is never counted as remaining. The cluster
  health pairs a machine with its member the same way.
  - Enough remain: the sheet says "While this node is away, no other control plane node may fail, or etcd and the Kubernetes
    API stop. etcd keeps 2 of 3 voting members and needs 2." With members to spare only the second sentence: "etcd keeps 4 of 5
    voting members and needs 3."
  - Too few would remain, for example a second member of three while one is down: refused, with the failed glyph and
    nothing to confirm: "poctos does not send this. Without talos-cp-2, 1 of etcd's 3 voting members answered with
    a leader, and its quorum needs 2: etcd and the Kubernetes API would stop. Bring the other control plane nodes
    back first."
  - The only voting member, the only control plane node: refused, "talos-cp-1 is the only control plane node:
    without it etcd and the Kubernetes API stop." A node that is a learner takes no vote away and is never the only
    one.
  - Discovery or the member list cannot be read, or the node's own member is not known for certain: refused, since
    what remains cannot be counted.

  The refusal is the sheet that sends nothing, as for a node that answers as another machine. It also refuses the reboot
  that would bring back a cluster that has lost its quorum already; `talosctl` can do that. A worker is not judged at
  all: etcd runs on control plane nodes only, so a worker may be rebooted or shut down while etcd's quorum is lost, as
  at any other time. Allowing these writes after a warning waits for after 1.0.
- **Friction by action**:

  | Action | Confirmation |
  | --- | --- |
  | Reboot | Sheet that says the pods stop and the machine restarts, the full hostname typed |
  | Shutdown | Sheet that says the machine stays off until someone powers it on (in the demo, that it starts again by itself), the full hostname typed |

  Both sheets have the same field and the same rules. What was typed is saved nowhere: it stays while the phone is turned and
  goes with the sheet, a lock and the process. Saved is only where the cursor stands, so the typing goes on there after a turn. Enter in the field confirms nothing. A press on the button that Android took away
  (a canceled release) sends nothing; see "Keys and pointer". A machine without a hostname gets neither a reboot nor a
  shutdown, and the sheet says so. The hostname to type is the name as the sheet and
  the machine list show it, with its domain when the node has one (`talos-worker-2.lan`). It must match exactly, and a
  blank one is matched by nothing. The button's label carries the hostname as untrusted text, drawn and spoken with its
  escapes.
- **An unknown outcome before.** When the last write to this machine has no known outcome, the sheet says so first:
  "poctos does not know whether the last reboot, 41 days ago, reached talos-worker-2. Check the machine before you
  send another." The time is an age in words (`ageAgo`), here and in the Actions: poctos has no date formatting for the user's locale
  yet, and a UTC time reads like an hour ago when it was a minute. With the phone's clock more than a minute behind the write there
  is no age. The confirmation carries that attempt, and `SendMachineWrite` refuses one that does not.

### Sending

`SendMachineWrite` is the only way a write reaches a machine.

1. It loads the cluster itself, checks the role, that the confirmation was given for this very write and answers the
   action's friction, and that no earlier write holds the machine (see "One write at a time" below). A confirmation is made only by the ui-kit sheet
   (`Confirmation.Typed`).
2. It asks the window for a `WriteTicket`: single-use, for this cluster, node and action, valid 15 seconds, and bound
   to the lock epoch and to the window it was confirmed in. No window, no ticket: nothing is sent. The window, the
   app's one write authority, checks the role and the friction again from its own repository and spends the
   confirmation (see "One write authority" below).
3. It opens the session and asks the node again what it is, as the sheet did: the confirmation may be minutes old, and
   the address may belong to another machine by now (a DHCP lease, a DNS name that resolves elsewhere). A node that
   names another machine, by name or type, is not sent the write (`OTHER_MACHINE`), and neither is one that cannot
   say (`UNVERIFIED`): nothing was sent, so the outcome is "not sent", never unknown. A control plane node is judged
   again as the sheet judged it, since a member may have gone down, or been sent a write, in the meantime: a write that etcd's quorum or the only
   control plane node would not survive, or that poctos cannot judge, is not sent (`ETCD_QUORUM`). Then, without interruption
   (`NonCancellable`): it checks the ticket, claims the machine, writes the "started" row of the action log, hands the
   ticket to the session's `MachineWrites`, and writes the outcome row. The write channel first refuses a ticket another window
   issued (`issuedBy`), then takes the write with `takeSend()`, which refuses it after any lock or background since the
   confirmation, once its window closed, even if a new one is open, after 15 seconds, and the second time; then it
   refuses a ticket for another cluster. talos-kmp's writer then asks the channel's `TicketCheck` right before every
   endpoint attempt leaves: the attempt's endpoint must be one the user confirmed, the write exactly the confirmed one,
   and the ticket still good (`stillAllowed()`), so a lock while the library waits for the next endpoint stops it.
4. The send is bounded: 1 minute, since the library ends a reboot's or a shutdown's call after 10 seconds per
   endpoint. It also ends when its session
   closes, as at a lock: the sender may still answer for 5 seconds after the close (`CLOSED_ANSWER_GRACE`), and its
   answer is taken. A full lock while an attempt waits for its TLS handshake is the case it is for: talos-kmp ends the
   client's sockets at once, an attempt that never reached the writing of its request sent nothing, and the channel
   says so (`NotSentReason.SESSION`) within moments (`TalosWritesTest.aSessionClosedDuringTheHandshakeAnswersNothingSentWithinTheGrace`).
   Only from the TLS layer on: talos-kmp's sockets are its to end once the TCP connection is up, so a lock during a TCP
   connect that hangs is answered only when the connect times out (5 seconds, the same as the grace) and may end as
   `SESSION_CLOSED`, an unknown outcome, the careful answer. The grace takes the sender's answer as it is, never better
   (an unknown stays unknown, an accepted write accepted).
   A sender with no answer by then, and the bound, end as an unknown outcome (`SESSION_CLOSED`, `TIMEOUT`), logged as such.
   So does anything the library throws,
   since the request may have left before it threw (`EXCEPTION`), and a cancellation from inside the library
   (`SENDER_CANCELLED`): the "started" row always gets its outcome, and nothing escapes to the screen. "Not sent" is said
   only where `SendMachineWrite` knows that the send had not begun, also for a cancellation: one that comes out of the
   action log after the send changes nothing in what the node answered. The screen decides none of this.

A lock closes the confirmation sheet, or the sheet still being prepared, and what was typed in it: it closed the window the
sheet was opened in, and behind the unlock nothing from before it may wait with a button to confirm. The progress view stays.
A window that ends by its time or at the app's background closes no sheet: the user may be reading it or typing in it, and the
send says that the window closed and sends nothing.

The typed hostname is in no saved state. It lives with its sheet, in `MachineWritesViewModel`: a rotation keeps it, and a
closed sheet, a lock and the end of the process lose it, so the next sheet always asks for the whole name. It is held as a
`TypedText`, which only the sheet's field in `ui-kit` can fill and which belongs to that one sheet: another one, for the
same write too, starts empty even if a screen kept the text.

One tap sends one write: the sheet closes into the progress view before the call starts.

**One write at a time**. While an earlier write of this phone to a machine has no end, `SendMachineWrite` sends
that machine nothing: the write ends as "not sent" (`EARLIER_WRITE`), with its row. `MachineHolds`, one for the app, owns
the rule.

- *What holds.* A write without an answer, and an accepted one until its machine was seen back. A refusal, a
  write not sent and an unknown outcome hold nothing: to send again after an unknown outcome is the user's decision, with
  a confirmation that names it. That outcome is asked for the same machine as below, not only for this registration, and
  asked again after the claim, since another send may have ended unknown in between. A later write sent to the machine it
  went to, by address or hostname, resolves it, since that one was confirmed with the unknown outcome named. A later write
  to another machine, one that has or had its address, does not. Of several unresolved ones the newest is named, and a
  later write resolves every one whose machine it shares the address or hostname with.
- *Only the machine the write was confirmed for ends its hold.* A screen finds a hold by address or name, so it may look at
  another machine: one that got the address meanwhile, or one of the same name. So before "back" ends a hold, poctos asks
  the node who it is and takes only the confirmed name. A node that says another one, or cannot say, ends nothing and is
  asked again at the next look; the 10 minutes go on. The name alone does not tell two machines with one name apart, so at
  another address than the write's a screen does not take over that the machine was seen leaving, nor pass on what it sees
  there: it frees the hold only after it saw the machine leave and come back itself. That is also how the same machine at a
  new address is freed. What stays open: of two machines with one name, the other one, when it restarts by itself within
  those 10 minutes while its screen is open.
- *"Off" frees nothing.* A phone that lost its own network sees what a machine that is off looks like. A machine switched
  on by hand is free once poctos saw it back, or after the 10 minutes.
- *It always ends.* An accepted write holds for 10 minutes after its answer at most (`MachineHolds.AT_MOST`, the
  `LATE_AFTER` of the follower), one without an answer for 10 minutes after its start, though the send's bound answers
  long before. There is no way past the hold but these.
- *The same machine* (`SameMachine`) is one in the same cluster, by the CA as for etcd above, at the same address or with
  the same hostname, the one the node itself gave. One of the two is enough: when they disagree, after a new DHCP lease
  or a rename, poctos takes the careful side and holds. So an address that went to another machine of the cluster is held
  for those minutes too, and two nodes with one hostname hold each other. Two machines that share neither never do,
  and a machine behind another CA is another one at whatever address. Both changed at once is a new machine to poctos.
- *Two at once.* The check and the claim are one step on one list in memory (compare and set), right before the "started"
  row. Of two confirmed sends exactly one goes out.
- *After a restart* the action log says what holds: an accepted write until its 10 minutes have passed, or the machine is
  seen back; a "started" row without an outcome is unknown. A log that cannot be read sends nothing (`LOG_UNAVAILABLE`).
  The log has no row for "back", so a machine seen back before the restart is held again until its 10 minutes are over or
  it is seen leaving and back.
- *The clock.* A write of this run is measured on a clock that counts deep sleep and cannot be set. One of an earlier run
  has only its wall clock time: from the first look on it is measured like the others, and a time in the future, from a
  clock set back, counts as now. So it holds 10 minutes from the first look of a run: not for good, but again after
  each start of the app until the clock has caught up. A clock set forward while the app was not running ends it early.
  The time of the accepted row counts, not that of the start: the answer can come minutes later when the phone slept.
- *Two control plane nodes at once.* Each one's judgement of etcd counts on the other, so the judgement, the claim and the
  "started" row of a control plane node are one turn per CA (`EtcdTurn`): the next one is judged with the first one's row
  in the log, so with that node away, and is refused if the quorum needs it. The turn is not held while the node answers
  the write. Waiting for it and judging take 15 seconds at most together (`JUDGE_BOUND`, a ticket's life), also when the
  log hangs, and a cancel ends both; nothing is sent then. It covers the writes of this phone only, in one run of the app.

The screen only shows that. While a write holds a machine, its actions are disabled, whichever screen, registration or run
of the app sent it and however its progress view was closed, and the Actions say which write, how long ago and for how many
minutes more at most. **Show progress** opens the view of an accepted write; a screen that did not send it follows the
machine too, so it ends the hold when it sees it back. It offers no view of its own earlier write beside another one's
hold. A screen reader hears the sentence once; the minutes stand apart and are not announced. A write without an
answer that another screen sent has no view here. While the app is locked nothing is followed, and the 10 minutes go
on. The actions stay off for the moment it takes to read the log. A write from another phone or from `talosctl` is not
seen.

**One write authority.** The app has one write authority, built by its graph: one `WriteWindow`, whose
re-authentication verifier is fixed when it is built, on the graph's `ClusterRepository`. The guarantee is identity,
checked at run time. Every ticket records the window that minted it; the write channel's
`TalosMachineWrites` is built with the graph's window and sends a ticket only when it is that window's
(`issuedBy(window)`, by `===`), so for a ticket of any other window nothing is sent, whoever built that window (a
feature, a test fixture, Metro's generated factory under a suppression). The authority reads its own inputs:
`ticket(cluster, target, action, confirmation)` loads the cluster from the window's own repository, checks the
certificate's role, that the confirmation carries this very write (registration, node, hostname, type of machine and action) and
that it answers the action's friction, and spends the confirmation, so a second
`SendMachineWrite` with a repository that makes a reader certificate an admin, or that skips the friction, gets no
ticket. The window mints only inside itself, with itself as issuer: the ticket's factory has no issuer parameter.
Constructor visibility is defence in depth, not the guarantee: tickets and open windows have private constructors with
internal factories (an internal constructor alone is not enough: another module calls one through a type alias without
a diagnostic, Kotlin 2.5.0), and the window, `OpenWriteWindow` and `SendMachineWrite` have private `@Inject`
constructors. Metro's generated factory still reaches a private constructor, behind an error-level deprecation that
`@Suppress("DEPRECATION_ERROR")` opens silently; the scan forbids that suppression and the name `MetroFactory` in every
source. `CapabilityFenceTest` (task `capabilityFence`, part of `check`) compiles the shapes of the review against the
domain with the build's compiler and checks every diagnostic by name, file and line, with positive controls. An app
graph test asserts by identity that the graph's window reads the graph's repository, that the graph builds one write
channel, which sends only that window's tickets and not a second window's, and that the gateway sends through it. Tests build an authority of their own with `domain-testing`'s `TestWriteAuthority`, behind an internal opt-in marker
that only the root build file enables, for test compilations; the domain's own test entries (`forTests`,
`ticketForTests`, `claimForTests`) sit behind another internal marker that only `domain-testing`'s build file enables,
and `ticketForTests` refuses on a window the graph built. `domain-testing` is on the main classpath of no
build of the app: build-logic fails any of its configurations that reaches it, but for the tests'.

**The write channel.** Every write goes out through one module, `data-talos-writes`,
which holds `TalosMachineWrites` and is the only module that declares talos-kmp's writes artifact and opts in to its
`TalosWriteApi` marker, by one line of its build file. The gateway builds its sessions and takes each session's
`MachineWrites` from the channel; it sends nothing itself, holds no window and hands the channel the session's client
only (`WriteConnection`). Metro builds the channel once in the app's graph with its one window
(`@Inject @SingleIn(AppScope::class)`, private constructor) and the graph hands it to the gateway; nothing names
`TalosWriteChannels` other than as a type outside the channel's module (`onlyTheGraphBuildsTheGateway`), so a second
channel needs Metro's generated factory under a `DEPRECATION_ERROR` suppression, which the suppression rule refuses.
Tests take `TalosWriteChannels.forTests(window)`, which accepts only a window a test built (`WriteWindow.builtForTests`).
The graph test checks that the channel and `SendMachineWrite` use the graph's window (`sendsOnlyTicketsOf`,
`confirmsWith`).

Each send takes its steps in this order: the ticket must be one the graph's window issued (`issuedBy(window)`, which
spends nothing); `takeSend()` hands out its write once while the ticket holds; a ticket for another cluster than the
session's sends nothing. The channel takes the session's client and asks the ticket once more (`stillAllowed()`, the
same pre-check as pock8s's). Then one private extension, `TalosClient.writerFor(ticket, write)`, builds the library's
writer of that client, always as `writer(TicketCheck(ticket, write))` (talos-kmp has no writer without a check), and returns
it with its check (`Armed`); the channel calls `reboot(node)` or `shutdown(node)` on it. talos-kmp asks the check right before every endpoint attempt leaves, with
exactly what that attempt sends (`OutgoingWrite`: the action, the node, the endpoint, the connection's trust, the
reboot mode, force). `TicketCheck` (internal, final, its one constructor takes the ticket and the write it handed out) says yes only
when, checked in this order (its `Refusal`: `SERVER`, `MISMATCH`, `LAPSED`):

- the attempt's endpoint is one of the confirmed cluster's (`WriteTicket.server`, a `ConfirmedServer` the window reads
  from its own repository when it mints the ticket), whatever cluster id the gateway wired the client to. Endpoints are
  compared structurally, not as text, and read exactly as talos-kmp's `TalosEndpoint.parse` reads them: a leading
  `https://` and trailing slashes dropped, the host without case, an IPv6 host with or without brackets, and port 50000
  when none is given. The domain keeps that reading of its own, as it has no library; `TalosWriteChannelsTest` holds it
  to the library's parser. And the attempt's connection trusts exactly the confirmed cluster's CA: talos-kmp fills in
  `OutgoingWrite.trust` from the client's own TLS setup, `CUSTOM_CA` with the SHA-256 of the DER of each certificate of
  its CA PEM, in order, lowercase hex. The check computes the same list from the CA PEM the window stored in the ticket
  (`ConfirmedServer.caPem`, the cluster's stored PEM, so no migration) and requires both to be equal: another CA, one
  certificate more or fewer, another order, a stored PEM without a certificate, or a trust the library cannot name
  (`UNKNOWN`) is another server (`SERVER`). The domain has no SHA-256, so the channel computes the digests (`trustOf`);
  `TalosWritesTest.aCaBundleIsReadAsTheLibraryReadsIt` holds that reading to the library's, on a bundle of two;
- the attempt is exactly the confirmed write: the same action, reboot or shutdown, the same node, the default
  reboot mode, no force. Any other action is refused, an upgrade that a later talos-kmp has again too;
- the ticket still holds (`stillAllowed()`): not expired, no lock or background since the confirmation, the same window
  open. The library may wait between two endpoints; a lock in that wait stops the write.

The check is idempotent, side-effect free and thread-safe, as talos-kmp asks of a check: it never takes the ticket, and
answers the same for the same state however often it is asked. It notes why it first said no, for the outcome only. A
refused endpoint ends as `NotSentReason.SERVER_CHANGED`, logged by that name and shown as "The write would have gone to
another server than the one you confirmed. Open the cluster and confirm again."; a ticket that stopped holding as
`LAPSED`, shown as "The reboot was not sent: the app locked or went to the background, the write window closed, or the
confirmation ran out before it went out."; any other refusal (a write other than the confirmed one) as
`TICKET_REFUSED`, shown as "The reboot was not sent: the confirmation was not accepted.". talos-kmp reports each as `TalosException.NotSent`: certainly nothing was sent, and nothing is
tried again. The channel catches what the call ends with in this order, as pock8s does:

1. `TalosException.NotSent`: `SERVER_CHANGED` when the check's first refusal was the server, `LAPSED` when it was the
   ticket, else `TICKET_REFUSED` (a mismatch, or a refusal the check did not note). The channel's own `stillAllowed()`
   after it opened the client says `LAPSED` too; a ticket `takeSend()` refuses stays `TICKET_REFUSED`, since used and
   lapsed look the same there. The domain's send says `LAPSED` for a ticket that ran out before it went to the channel
   (logged `EXPIRED`), and `LOCKED` or `WINDOW_CLOSED` for the others, as before.
2. A cancellation: rethrown as it is, never taken for "nothing was sent", since the request may have left. On the JVM a
   cancellation is an `IllegalStateException`, as the library's fence refusal is, so this catch comes first.
   The domain's send tells its own cancellation from one that came out of the call (`SENDER_CANCELLED`, an
   unknown outcome).
3. `TalosException.UnknownOutcome`: an unknown outcome, by its gRPC status or `NO_ANSWER`; `SESSION_CLOSED` when the
   session closed (a lock, an eviction or a removal close its client), which talos-kmp reports for a write the close
   cut short, even before its request left.
4. Any other `TalosException`: refused, through the gateway's mapping (`WriteConnection.failure`), but
   `TalosException.Unavailable` from a closed session is "not sent" (`NotSentReason.SESSION`): talos-kmp gives it for
   a client closed before an attempt, with nothing sent. A node the library cannot name never gets here: the send's question
   who the machine is fails first, and the channel refuses it before it builds a writer, both "not sent" (`UNVERIFIED`).
5. `TalosFenceRefusedException`: talos-kmp's path guard refused a request its writer should not have made, a fault of
   the library with nothing sent: refused, "talos-kmp refused to send the write, a fault of the library; nothing was
   sent", logged as `LIBRARY_REFUSED`, and not tried again. Any other `IllegalStateException` is not caught: the
   domain's send makes it an unknown outcome (`EXCEPTION`).

The session marks its connection closed (`WriteConnection.closed`) before it closes its client, so the outcome of a
write the close cut short names it. Since talos-kmp types its fence refusal and its closed client,
nothing is decided from an untyped `IllegalStateException`.

talos-kmp runs the call on its transport's streams, which queue no write behind other calls; the channel adds nothing
for that.

What stays different from pock8s, and why: poctos has one adapter, so `writerFor` is private to
`TalosMachineWrites`, where pock8s has it internal at the top level of its `TicketCheck.kt` for its three (writes,
exec, port forward). A refusal is `WriteResult.Refused` with a `TalosFailure` and an optional log word (`detail`),
where pock8s has `WriteResult.Failed` with a `KubeFailure`; both log `LIBRARY_REFUSED`. A cancellation out of the call
is rethrown here, and the domain's send makes it `SENDER_CANCELLED`; pock8s's channel makes it `SESSION_CLOSED` itself.
The closed client has two typed outcomes here (`Unavailable` before an attempt, `UnknownOutcome` under way), where
kube-kmp has one exception with a flag (`KubeClientClosedException(maybeSent)`). A Talos client always trusts its
cluster's CA, so poctos has no insecure or plain-HTTP trust to refuse; pock8s does.
A write here has no body: the check compares the action, node, endpoint and flags that talos-kmp names, not a request
body. The write channel's module is JVM only, so its ABI dump is a JVM dump, without a klib dump.

Only the identity of the cluster is bound, not the certificate (one identity per registration). The CA is compared at
send again, attempt by attempt, from what the library reports and not from the gateway's word: a client of the confirmed
endpoints that trusts another CA sends nothing (`TalosWritesTest.aClientOfAnotherServerSendsNothing`). The friction of a
write is the strictest of every registration of the same server ("Writes"). `TalosWriteChannelsTest` shows a ticket of a
second window, a client of another endpoint, a write that is not the confirmed one, a ticket that lapses between two
endpoint attempts, a ticket that lapses while the client opens (no writer is built), a ticket for another cluster, the
library's own refusal, a client closed before an attempt, another CA (`anotherCaIsAnotherServer`), one certificate more
or fewer or reordered (`anAddedCertificateIsAnotherServer`) and a trust the library cannot name
(`anUnknownTrustIsAnotherServer`), each sending nothing; a cancellation out of the call rethrown, another
`IllegalStateException` not taken for "nothing sent", and a write the session's close cut short an unknown outcome
(`SESSION_CLOSED`).

**The write fence.** Only the write channel, `data-talos-writes`, may compile against talos-kmp's writes artifact; a
module without it cannot call a write, and no `@Suppress` changes that, because the root build file raises a suppressed
error to an error in every compilation (for the upper-case spelling; the compiler matches a name ignoring case, and the
suppression rule refuses any other spelling: a lower-case `missing_dependency_class` lets such a module hold a ticket as
`Any`, though the compiler's back end still cannot call a missing class); `checkCompileClasspaths` requires that flag in
every compilation's arguments and refuses any argument it does not know, so a module that sets its arguments instead of
adding to them, or adds one that lowers warnings, fails. `ModuleDependencyRules` knows the kind (it may depend on
`domain` alone, and only `data-talos` and the app may depend on it) and lets no other module declare the artifact.
`checkCompileClasspaths` (build-logic, wired by the root build file in every module, part of `check`) judges what each
Kotlin compilation, main and test, really resolves and hands the compiler: the writes artifact by module identity, also
when an included build substitutes it, by what the dependents requested (a renamed project that substitutes it) and by
content (any jar, klib or class folder holding the library's writes package, whatever its name), and talos-kmp's write
marker only in the write channel; the test fixtures' marker in no main compilation (the root build file gives it to the
test compilations by their own names, `test`, `hostTest`, `debugUnitTest`, not by a task's name); and in a main
compilation, every file, wherever it lies, is explained: a resolved artifact of a module, or of a project from one of
the build's main variants (the api and runtime elements of its targets that are not tests) and with the project's own
capability (`group:name`), or what Gradle's transforms made of one, the main output (class folders of the compilations
that are not tests, and the Android library jars of a variant not named like a test) of the module or of a project it
depends on, and the jar its main targets' own artifact task packs; a project of this build explains nothing by being
resolved, so test output added to its main variant as an extra artifact fails), the module's own Kotlin metadata
transforms or a variant's R classes, or a platform's library: of the Android SDK only a platform's `android.jar`
and the build tools' lambda stubs; Gradle's caches explain nothing by themselves, so a `files(…)` dependency placed
there fails, and a custom variant or another capability of a project fails; a `files(…)` dependency, a jar packed from
test output or a folder outside the build is not. The gateways build for the JVM alone, which Android consumes: the
classpath fence does not hold on Kotlin/Native, so another target fails the build. `checkWriteFence`, a task of its own
with its own heap in each gateway, compiles the snippets of `build-logic/src/main/resources/writeFence/<module>` with
the catalog's Kotlin compiler, which must be the plugin's, against the module's own classpath and arguments, with the
module's name, language and API version (the gateway applies no compiler plugin; the write channel applies Metro, which
only generates the channel's factory, so its snippets compile the same without it), each snippet on its own, and
requires exactly the errors each snippet expects, a non-zero exit for a snippet that expects errors, a zero exit and
class files for a positive control, and no crash or internal error in the output; in a corpus that must fail (the
gateway's, and the confirmation fence's feature), a snippet that names no error fails the canary instead of passing as a
control. The gateway's nine snippets are the shapes to refuse, each line with the exact errors it must get: a write on
the writer and on the client as talos-kmp 0.2.0 had it, the adapter's upgrade as it once was, a check as a lambda or an
object, the writer as a reference carried out as a value, a `TalosWriterProvider` of its own (only talos-kmp implements
it, and no writer can be handed out or asked for), the artifact's types under a type alias and an import alias, the
marker opted into in source, a suppression around a write and around a mint, and a ticket or the channel's check minted
by hand. Two of the write channel's three snippets are their twins and must compile, so a fence that holds for another
reason fails as a control; the third says that the library has no upgrade, and fails when it has one again.
`WriteFenceReportsTest` pins each corpus's size (`SNIPPETS`), so deleting a snippet fails, and whether it must fail
(`MUST_FAIL`). Every report carries the build's id, and the domain's `WriteFenceReportsTest`, in the task
`checkWriteFenceReports` that runs after all of them, fails unless each module's reports are of this build, judged the
compilations the root build file found and say `OK`. The same in pock8s (`data-kube-writes`, `KubeWriteApi`).

**What still rests on a scan.** Outside the identity and the compiler: who in `domain` mints, asks the window for a
ticket or opens a window; the suppression rule (`INVISIBLE_*`, `DEPRECATION_ERROR`, `OPT_IN_*`, friend paths, no
source naming `MetroFactory`, matched ignoring case; every suppressed name a plain literal in upper case, as the
compiler matches a name ignoring case but makes a suppressed error an error only for the upper-case spelling;
and every `Suppress` in the code is `@Suppress(` or `@file:Suppress(` naming its warnings
in plain literals: no bracket form `@[Suppress(…)]`, no use-site target, no qualified, referenced or backticked `Suppress`, each rule reading the code as the compiler does, without comments and backticks); the opt-in flags, kept to their build-file lines (the two markers of the write authority, the write channel's opt-in to talos-kmp's marker, and `ui-kit`'s to the confirmation marker); no `expect` and no `actual` declaration of any kind in main code
outside `domain` but data-db's `DriverLock` (an `expect` class actualised by an alias of a kind of confirmation would
make one without the marker; the scan finds the modifier itself, without comments and
strings, so no annotation, nested argument or `@[…]` between it and the declaration hides one); reflection and the Java class list; and the build-file text
rules with `checkSourceFolders`. Over all main code, the domain's too, that a `Confirmation` is made in one place and its typed
text filled in one place, the button and the field of `ui-kit`'s confirmation sheet, and that no source opts in (the compiler
keeps both to `ui-kit` and the domain, below); and that the sheet shows the plan whose write it puts into the
confirmation. The window compares the write the caller names with the one the sheet showed, in every part; that the target's
hostname belongs to its node is what `SendMachineWrite` asks the node right before the send (step 3), not
the window. A second gateway or write channel built with a second window would accept that window's tickets;
`TalosSessionFactory` takes the write channel as a constructor argument, `TalosWriteChannels` has a private
constructor, and only the graph builds the ones the app uses, which `onlyTheGraphBuildsTheGateway` checks: outside the
gateway and its write channel, only `AppGraph` builds a `TalosSessionFactory`, outside the write channel only `AppGraph`
builds a `TalosWriteChannels`, and no code names either other than as a type: after `:`, in a type argument list (a
`<` after a capitalised name; `1 < 2` is a comparison), after `is` or `as` (not a backticked function named so), or in
an import without `as`, with nothing after it that reads it as a value; every other use (a call, a reference, the
companion held as a value, `?.`, an `if`, a scope function, an alias) fails. Of the
write fence (below), the opt-in rule is a scan: no source names talos-kmp's `TalosWriteApi`, so no `@OptIn` can stand in
for the write channel's build-file line, and `DEPRECATION_ERROR` stays a scan only, as no compiler flag raises it beyond
an error.

**Confirmations come from the confirmation sheet.** What the user did, today always a
typed hostname, is a `Confirmation`, and only `ui-kit`'s confirmation sheet (`WriteConfirmation`) makes one; the
machines feature passes it on. The sheet takes one `WritePlan.Ready` and reads all of it there: the action and the machine on
its button, the name to type, and the write the confirmation carries (`ShownWrite`: registration, node, hostname, type of
machine, action). So a screen that mixes up the action or the machine of a confirmation sends nothing. The typed hostname's field, and the log's filter (technical text that may name a host
or a secret, with autocorrect off), ask the keyboard not to learn what is typed, through `ui-kit`'s `KeyboardPrivacy`,
pock8s's, which the Android app provides at its root (`ProvideKeyboardPrivacy`); no other module provides or implements
one (`KeyboardPrivacyProvidersTest`). It sets `IME_FLAG_NO_PERSONALIZED_LEARNING` and `TYPE_TEXT_FLAG_NO_SUGGESTIONS`,
and both are requests: on an emulator Gboard went into its incognito mode in the log's filter and still showed its
strip of suggestions (13 December 2026), so poctos promises no keyboard without suggestions.

Only the sheet makes one, and only its field fills the typed name. The compiler keeps both out of every module but `ui-kit` and
the domain, so no screen can fill it in for the user (`TypedText.type` carries the same marker), and a scan pins the two places
inside those: every kind (`Typed` is the only one) is a final class whose constructor carries
the domain's internal opt-in marker `ConfirmationMaker` (level error), none is a data class (a `copy` would make one
without the constructor), and `Confirmation` is sealed. No source outside `domain` can name an internal marker, so
`@OptIn` of it fails with an invisible reference, whose suppression the build makes an error when it is spelled in
upper case (the compiler matches a suppressed name ignoring case, so `@Suppress("invisible_reference")` compiles and
only the suppression rule refuses it); only a compiler flag opts
in, set by `ui-kit`'s build file and, for every test compilation by its own name, by the root build file.
`checkCompileClasspaths` refuses the flag in a main compilation of any other module, metadata compilations
included (opt-in is checked by the compiler's front end on every target, unlike the write fence's
classpath). The canary `checkConfirmationFence` compiles the forgeries against `feature-machines`'s own classpath and
arguments (the constructor, a type alias, an import alias, references, `@OptIn`, its suppression, a kind or subclass of
the feature's own, `copy`, destructuring, spending a confirmation again, and filling in the typed name) and requires each error; `ui-kit` compiles
their twins; `WriteFenceReportsTest` pins both corpora. What stays a scan: a suppression of the opt-in error (`OPT_IN_*`,
which the compiler accepts; the suppression rule), a suppression of the invisible reference in any spelling but upper
case (the same rule), an `expect` class actualised by a type alias of a kind
(`noMainCodeOutsideTheDomainAliasesAnExpectedClass`; latent here, as an `actual typealias` refuses the kind's default
argument), the flag's two build-file lines and the marker named only where it
is declared and in those two build files, and the two places below. The domain itself can name its marker, and `ui-kit` has the
flag, so neither the compiler nor the canary judges what stands in those two modules. There
`WriteGateArchitectureTest` pins the one `Confirmation.Typed(…)`, the one call of `type(…)` with what the field got, the one
assignment of the field's text, and the three places that name the marker, none of them an `@OptIn`. At run time `SendMachineWrite` spends a confirmation the first time it takes it, and both it and the
window require that it was given for this very write and answers the friction they decide from their own repository.
Its internal `readOnly()`, for the R8 probe of `MinifiedGatewayTest`, has no write channel, and its sessions send nothing.

Only `SendMachineWrite` touches a session's `MachineWrites`, only the window mints tickets, only `OpenWriteWindow` opens
a window, and only the write channel can write at all: no other module compiles against talos-kmp's writes artifact.
Inside the channel the compiler holds nothing, so `WriterBytecodeTest` reads the module's compiled classes, where every
source shape has become one of a few instructions. Its tests have the same names as pock8s's: the module is read
(`theModuleIsRead`); exactly one call builds a writer (talos-kmp's `TalosClient.writer` or a
`TalosWriterProvider.writer`), in `writerFor`, never `writer$default` (`exactlyOneCallBuildsAWriterInWriterFor`); its
check is a `TicketCheck` built right before in that method (`theCheckIsATicketCheckBuiltRightBefore`); `TicketCheck`
is final, with its one constructor, the module's only `SendCheck`, and nothing extends it
(`theTicketCheckIsTheOnlyCheckAndFinal`); no class is a writer or a writer provider
(`noClassIsAWriterOrAWriterProvider`); no lambda becomes a check and nothing names `SendCheck.Always`
(`noLambdaIsACheckAndNothingNamesTheCheckThatAllowsEverything`); and no public declaration names a type of the writes
artifact (`noPublicDeclarationNamesATypeOfTheWritesArtifact`). What is public is the module's committed ABI dump,
`data-talos-writes/api/data-talos-writes.api` (Kotlin's ABI validation; `check` runs `checkKotlinAbi`, and
`updateKotlinAbi` writes the dump after a deliberate change), with the generic signatures of the classes and members
it lists, which the JVM dump leaves out. The artifact's types are the classes of the jar that holds `TalosWriter`,
which include `RebootMode` and `WriteAccepted`. Another action, a reboot mode and force are refused by the
check before an attempt leaves, which `TalosWriteChannelsTest` shows. `WritesArchitectureTest` (in `data-talos-writes`)
keeps tickets used by the channel alone: no other main code outside the domain takes a ticket's write or asks a ticket
anything. No scan names the library's writes or guards a session's ports: code that reaches a port holds at most a ticket of the one window for exactly the confirmed
write, and the channel sends nothing else.
The gateways (`data-talos` and `data-talos-writes`) name, by import or fully qualified, only the packages and
classes of a list in the domain's test (`theGatewaysNameOnlyTheAllowedPackages`): the domain, the write channel's, talos-kmp's
client, config and writes packages (only the write channel compiles against the last), Kotlin's, coroutines and the
parts of Bouncy Castle that read the talosconfig,
so no request of Talos's protocol, no generated machine service client and no gRPC, Wire or OkHttp call around the
library (this replaces the earlier rules on the protocol's requests and method paths); an entry no longer used leaves
the list, and the Java class list covers the JDK's own HTTP clients. No main code names what Kotlin imports from
`java.lang` without an import to start a process or a thread, walk the stack, make a module layer or load native code
(`ProcessBuilder`, `Runtime`, `Thread`, `System.loadLibrary` and their kin), nor `kotlin.concurrent`'s `thread`,
`timer` or `fixedRateTimer`, but SQLCipher's library load. No main code outside the gateways names a request API
(`noOtherMainCodeNamesARequestApi`): OkHttp, Wire, gRPC, Talos's protocol (`dev.talos.api`), Ktor's request builders
or the JDK's HTTP clients, so the list of the gateways and this rule together keep the earlier coverage of the
protocol's requests.
Architecture tests in `domain`, `data-talos` and `data-talos-writes` check it as the compiler reads the sources (`KotlinSource`, as pock8s's:
no comments, no backticks, the code in string templates included), on every Kotlin file of the repository outside the
projects' build output and the test source sets, wherever it lies (`ShippedSources`). No module may suppress Kotlin's
visibility checks: every Kotlin compilation raises `ERROR_SUPPRESSION` to an error (root build file), which catches a
suppressed `INVISIBLE_REFERENCE` split over a concatenation or kept in a constant, but only in the upper-case spelling
(the compiler matches a suppressed name ignoring case), so the domain's scan refuses a name in any other spelling, keeps that flag in place, keeps the
flags that undo it out, refuses a suppression of the error-level deprecation of Metro's factories (`DEPRECATION_ERROR`,
and no source names `MetroFactory`) or of an opt-in error (`OPT_IN_*`), keeps the two opt-in markers of the write
authority named only in `domain`, `domain-testing` and the root build file and enabled only on their two build-file
lines, and asks every `@Suppress` for plain literals. No main code reflects, the build logic's
included: no class by name or by a class loader; no methods, constructors, fields or nested classes of a class by
property, by getter (called or as a function reference, `Class<*>::getMethods`) or in a scope function, and no reference
to them (`::members`); no `Class<…>` or `KClass<…>` as a type or in a cast; no new instance; no access override, no
method handles, no `Unsafe`, no `ServiceLoader`; nothing of `java.lang.reflect`, `java.lang.invoke`, `kotlin.reflect`,
`kotlin.jvm.internal`, `sun.misc` or `jdk.internal`; no JavaBeans (`java.beans`, the `Introspector` and its
descriptors), no `javax.script`, no `ObjectInputStream`; and a class object only as an argument or for its name. No
shipped folder holds a `META-INF/services` file, which would let `ServiceLoader` build a class by name, and there are no
Java sources: `internal` is public in the bytecode and invisible to Java, so either would reach a ticket's constructor
or a window's `open` past every other rule. To end the list, main code names only the Java platform classes it uses
today, by import or fully qualified, from an exact list in the test, and nothing of `sun` or `com.sun`; of `jdk` only
`jdk.security.jarsigner.JarSigner`, with which the build logic signs the bundle for Google Play. A new one fails the test
until the list changes in a reviewed commit. The rules, their names and their shapes are the same in pock8s and poctos;
only the domain's own rules and the lists of today's legitimate uses differ.

The scans read every file of the repository outside the projects' build output, the tooling folders and the test source
sets (a fixed list of their names), wherever it lies (`ShippedSources`, domain-testing), the build logic included: a
folder a build file added to a source set is read like `src/commonMain`, and so is a folder named `build` that is not a
project's output. As a stopgap in text, no build file adds a directory to a source set or sources to a compilation
(`srcDir`, `srcDirs`, `setSrcDirs`, `directories`, `source(…)`, `sources`, the variant API's `add…SourceDirectory`),
creates a source set, uses `dependsOn`, names a set, a build type or a flavour like a test, touches a task's running
(`enabled =`, `onlyIf`, the task graph) or its actions (`actions`, `doFirst`, `doLast`), the check, its inputs or its
report, reaches another project (`rootProject`, `project(":x").…`, `allprojects`, `parent`) or calls by name
(`withGroovyBuilder`, `invokeMethod`, `javaClass`, `getMethod`), but the uses the domain's test lists line by line with
their reasons. Every `.kts` and `.gradle` file counts; the root build file, which wires the check and is reviewed by
hand, and the build logic's Kotlin are held to the `srcDir` rule only.

Main code must come from where the scans read. `checkSourceFolders` (build-logic, wired in the root build file, part of
`check` in every module) collects what every main compilation reads, its source sets' folders and its compile tasks'
sources (so `source(…)` on a compile task counts), and each Android variant's Kotlin and Java folders and compilers, in
every module with a Kotlin or Android plugin, and judges every file in them. It fails on a file outside the module, in a
folder named like a test set (`test…`, `…Test…`) or like a skipped one (`build`, `build-logic`, `node_modules`, a dot
folder), or in the build output but the generated code of Compose resources and SQLDelight for a main set; and on a
module with such a plugin whose check read nothing. It is tamper-evident and content-hashed: the root build file gives
every check the id of the build, new in every build and kept in the root script only, and the check writes it into its
report with the fingerprint (count and SHA-256) of the files it judged, then `OK`. The domain's `SourceFolderReportsTest` runs
after every check, in a task of its own that the domain's `check` runs (`checkSourceFolderReports`), and gets the id, the
root's list of modules (so a module with a Groovy or renamed build file counts) and the root's own copy of what each module
compiles; it collects those files itself, fails
unless every module's report is of this build, holds the same fingerprint and says `OK`, and judges the files itself. A
check switched off, skipped, left out, fed another map or replaced cannot pass unseen. The test runs in every build, as
the id is new in every build.

Residual risk: build scripts are trusted code. A deliberately obscured build file can defeat the text rules, which do
not chase names split over strings, and it can still feed `checkSourceFolders` another map or replace its work. The
authority is therefore the compile-task check with its tamper-evident, content-hashed report, as the domain's test
recomputes and judges it; a build file that reached the root build file's wiring or the domain's test task could still
defeat that too, so every change to a build file needs a human review. The structural write wrapper (the write channel
and its fence, above) answers it for the writes: no write compiles outside the write channel, whatever the scans
read, which `checkCompileClasspaths` judges on what each compilation resolves.

### The action log

A table of the database, never uploaded. A sent write has two rows under one attempt id: "started" before the call
(time, cluster id and name, its CA's SHA-256, kept also after the cluster was removed, the certificate's roles, node,
hostname, action), then its outcome: accepted with the actor id, refused with the reason, or unknown with what made it
so (`TIMEOUT`, `SESSION_CLOSED`, a gRPC status). A confirmed write that was not sent gets one row, "not sent", with why
(`NO_WINDOW` when the window had ended before the confirmation, `WINDOW_CLOSED` when it closed after it, `LAPSED`,
`TICKET_REFUSED`, a session that did not open, `OTHER_MACHINE`, `UNVERIFIED_TIMEOUT`, `EARLIER_WRITE`). What was not
confirmed, or what the certificate's role does not allow, is no confirmed write and gets no row. A "started" row without an outcome, after the process died, reads as "outcome unknown". Never a server
message beyond a short status, never a key. The table is append-only and keeps its newest 5,000 rows; triggers refuse an
update and the deletion of a newer row. The rows outlive their cluster. The table has no column for an installer image
and its check allows only the actions `REBOOT` and `SHUTDOWN`, as no release ever sent another. poctos shows a machine's
last write in its **Actions**; there is no export in 0.6. "Last write" is an earlier one whose outcome is unknown and
unresolved (see "One write at a time"), else the latest attempt that was sent: one with a "started" row and no "not sent"
after it. A confirmed write that was not sent left the machine alone, also when it had its "started" row already, as when
the session closed right before the send. So it neither stands for the last write nor hides an unknown outcome before it.

### After the write

Three outcomes, each shown as such, never mixed:

- **Accepted.** "Reboot of talos-worker-2 started." The view's title is the action, "Reboot" or "Shutdown", and a muted line under
  it names the machine and its cluster, as untrusted text. The progress view then polls `machineStatus` of the node every 3
  seconds and shows each step it saw: leaving (rebooting, shutting down, upgrading), out of reach, booting, running
  and ready. It ends when the node, after it was seen leaving, has been running and ready for 15 seconds without a break
  (`READY_FOR`): Talos can say ready, a look later not ready for its static pods, and ready again 15 seconds after that.
  Until then, and while the node does not say that it is the machine of the write, the view says that it answers again and that
  poctos watches. If it has been ready that long, the 10 minutes are over and it gives another name or none, the follow ends
  with "talos-worker-2 may not be back. The machine at this address gives another name, or none. poctos has stopped
  checking."; a question that did not reach it is asked again first. Not ready, another stage, a failure, a lock and
  15 seconds without a look start them again; the hold on the machine ends with them, not before. While a machine that
  accepted the write gives no answer, the step is what is meant to happen, with the progress glyph: "No answer, as expected while it
  restarts", or after a shutdown "No answer. poctos checks whether it stays off." It is "Out of reach", unknown, once it is late,
  after an unknown outcome, and when a look failed on anything but the connection. After a shutdown, a node
  that no look reached for 30 seconds reads "No answer from talos-worker-2 for 30 seconds, so it is probably off. Power it
  on to bring it back." poctos looks on until 10 minutes have passed since the answer, so a node switched on by then
  reads booting and back. Only time in which poctos looked counts: a lock or more than 10 seconds between two looks starts
  the 30 seconds again, and one look counts for 15 seconds at most, since the app may have been frozen in it. After 10
  minutes without the end it says "talos-worker-2 is not back yet" and keeps polling. After a shutdown, once the node
  was seen leaving, any failure to reach it counts as out of reach, since a machine half shut down can fail TLS or
  refuse before its port closes; and a shutdown that only ever failed to answer for another reason ends after those 10
  minutes and 30 seconds of such looks with "talos-worker-2 could not be reached; it may be off", instead of polling
  for good. Seen leaving means that a poll got an answer with a stage other than running that poctos knows. A failed poll
  alone is none, since a phone without network sees the same, and the request may have been lost with it. A node that is
  running and ready and was never seen leaving reads "No restart seen yet", never "nothing happened": a reboot by kexec can
  fall between two polls, and when every poll during the restart failed, or a lock covered all of it, poctos saw none either;
  the write then holds its 10 minutes. On a worker that is the likely cost of one missed look: it says "rebooting" for a second,
  is ready again after about 10, and stays held for the rest of them. Polling is a read: it runs through `WhileUnlocked`, goes on
  after the window closed, and goes on behind a closed view until its end or those 10 minutes; an open view polls on
  after them.
- **Refused.** The node's reason in place, as for a refused read, and "Nothing happened."
- **Outcome unknown.** A state of its own, with its own glyph (a question mark in a broken circle) and words,
  neither success nor failure: "poctos cannot tell whether talos-worker-2 received the reboot. Check it before you
  try again." The progress view polls anyway, so the user sees what the node does. There is no retry button; sending
  again needs a new confirmation, which names the unknown outcome, inside an open window.

Not sent (the window closed, the app locked, the session did not open) says why and that nothing was sent.

### Tests

- `data-talos`: the writes against `FakeApid` with `FakeWrites` (talos-kmp's, copied): each role, container mode, an
  accepted write, a timeout and a broken call (unknown outcome), the mapping of each result, a used ticket, a ticket
  of another cluster, a client of another server.
- `data-talos-writes`: the channel's refusals on a client whose writer asks the check before every endpoint attempt as
  talos-kmp's does (`TalosWriteChannelsTest`: a second window, another endpoint, another write, a lapse between two
  attempts, a lapse while the client opens, another cluster, another CA, an added certificate, an unknown trust, the
  library's own refusal, a client closed before or during the write, a cancellation out of the call; the domain's
  reading of an endpoint against talos-kmp's parser),
  `WriterBytecodeTest` on the module's classes and its ABI dump, and `WritesArchitectureTest` on who uses a ticket.
  The canary's corpus (`checkWriteFence`) in both gateways.
- `domain`: the window, the ticket, the proofs, the gate (role, friction, window, lock, one write per confirmation,
  the log rows, the bound, a session that closes), the etcd judgement and its refusals (one of three down
  refuses a second, the only control plane node, a learner is no voter, a healthy cluster of three is allowed, and
  again right before the send; `EtcdRiskTest`: a second control plane reboot right after the first is refused until
  the first is back or 15 minutes have passed, back only at the end of the restart as measured (a health flap
  without a departure, or Go's zero time, is not back), a later refused attempt does not hide an accepted one, a write
  through another entry with the cluster's CA counts, a machine not running does not count, and the node's own member is
  found by its address in the member's URLs, by its short name only without one, and refused when it is not known), the
  strictest friction of a server's registrations (`WriteDecisionsTest`, `ConfirmedServerTest`), the follower.
  `WriteGateArchitectureTest` keeps the domain's side narrow. `OneWriteAtATimeTest` is the hold: a second registration,
  one removed and imported again, the address or the name alone, another machine, another CA, two sends at once (also
  one that comes between another's check and its taking), two control plane nodes at once, a restart, a late answer, a
  wall clock that jumps either way, the end after 10 minutes, the first ready and "off" that free nothing, an unknown
  outcome through another registration, a cancellation out of the log after the send. `WriteAuthorityWiringTest` holds
  the app to one `MachineHolds`.
- ViewModel: the window (opens only with a fresh authentication, closes on time, background and lock, checked at send
  time), one write per confirmation, no retry after an unknown outcome, the progress from a scripted `machineStatus`
  sequence.
- UI: Roborazzi goldens of the sheets (reboot, shutdown, the control plane warning, the etcd refusals, the unknown
  outcome before) and the progress view in each state, also at twice the font size; the typed hostname, which only
  the exact text answers; and in the whole app (`WholeAppKeysTest`) a reboot and a shutdown by keyboard, with a press Android
  took away, a rotation, a lock and the end of the process.
- Live (`LiveTalosWritesTest`, a throwaway docker cluster). The rule: never reboot a real
  machine, at most Talos in docker. It runs only when every node reports the platform `container` and Talos
  1.12 or newer (`LiveWriteGuard`, talos-kmp's rule), whatever the talosconfig names, so no write can change a
  machine. No option, environment variable or property lifts the guard. A live cluster comes from `LiveCluster` only,
  the one source of the repository but the build scripts that reads the environment (`LiveWriteGuardTest` scans
  every source, main, test and support sets alike, and allows system properties only in the tests that read the
  build's own and connect to nothing). Outside the gateway, the app and `LiveCluster`, only a listed set of tests
  against `FakeApid` and the test PKI, and the shrunk gateway's probe, may name `TalosconfigImport`,
  `TalosSessionFactory` or `TalosClient(s)`, so a talosconfig read from a fixed path is caught as well. `LiveCluster.read` hands
  out the reads of a session, never its writes; `LiveCluster.Write.sessions` hands out sessions with writes only
  after it asked every member for its `Version` through those very sessions and the guard said yes. The scan is
  shown failing on each way around it that was found: a second function in the guarded test, the environment read
  in a helper of another file or of a test-support module's main set, a write through `with(client)`, `getenv`
  imported or referenced, a talosconfig from a fixed path, a guard asked on versions a test made up, sessions handed
  out before the yes. Each write to each node is planned and sent through the gate: with a role that allows
  it, the node answers `FAILED_PRECONDITION` ("not supported in container mode"); with one that does not, the gate
  refuses, and sent as if the certificate were `os:admin`, Talos refuses with `PERMISSION_DENIED`. On a cluster of
  one control plane node, that node's plan is refused as the only control plane, and its send is not sent. A
  real reboot cannot run in docker.
- Live, after a real write (`LiveVmFollowTest`), on one throwaway Talos machine in QEMU that talos-kmp's
  `compatibility/talos_vm.py` makes; skipped unless `POCTOS_IT_VM` names its directory. poctos only reads there:
  `LiveCluster.vm` hands out the reads, through `127.0.0.1` and with `os:reader` alone, and talos-kmp's `LiveVmWriteTest`, behind its own guard, reboots the machine and
  shuts it down at the same time, in another process. Run on 16 December 2026, Talos v1.14.8:
  - The machine is the only control plane node, so poctos itself refuses both writes: the plan is refused as the only
    control plane, the send is not sent (`ETCD_QUORUM`) with its row, and no ticket reaches the write port. A reboot sent
    by poctos and accepted needs a second machine, a worker: the next item.
  - A reboot reads leaving from the first poll, out of reach after 17 s, booting after 20 s, back after 59 to 80 s; when
    Talos took longer to stop the pods, back after 104 to 116 s. Every accepted reboot was seen leaving.
  - A shutdown reads leaving, out of reach after 18 s and off after 48 s, 30 s after the machine's end. Powered on within
    those 30 seconds it reads booting and then back.
  - A reboot that never arrived, outcome unknown, reads "waiting" for as long as it was followed (33 s).
  - "Back" can come too early: after 6 of 15 reboots Talos said running and ready, a second or two later not ready
    for its static pods, and ready again 15 s after that. After 5 of them the follow had ended at the first. Now
    it ends after 15 s of ready without a break, so the times above are 15 s longer; not run again on the machine.
- Live, poctos's own writes carried out (`LiveVmWriteTest`), on the worker of two throwaway Talos machines in QEMU that
  `talos_vm.py create DIR --worker` makes; skipped unless `POCTOS_IT_VM_WRITE` names their directory. All of it is the app's
  chain: window, plan, typed hostname, send, hold, write channel, the action log in a database file, the follower.
  `LiveCluster.vmWrite` is the one way there, and every ticket is judged anew right before the channel gets it
  (`VmPairGuard`, each condition planted in `VmPairGuardTest`): the endpoint is `127.0.0.1`, at the run's port or a relay of
  the test; the one CA is the run's; both QEMU processes run with the script's command line word for word, so with no network
  but the cut-off one and the cable between them; the cluster's members, etcd, hostnames, hardware UUIDs and versions are those two machines'
  and no other's; the confirmed target is the run's worker, and the write the ticket itself holds is the confirmed action on
  that worker. The answers are 3 seconds old at most. What is missing,
  unreadable or different sends nothing. The guard for docker is unchanged. Run on 16 December 2026, Talos v1.14.8, times
  from the answer:
  - All nine tests passed in one run on a fresh pair, through the Gradle command in `CONTRIBUTING.md`, in 45 minutes without a
    sleep of the computer (the wall clock and the monotonic one agree). Before, test b had failed once on its own
    expectation, that a look finds the worker out of reach; that reboot fell between two looks. It was corrected and rerun
    alone then.
  - Five reboots in a row, four rounds, each with a new boot id: leaving at the first look, out of reach after 3 s, booting
    after 6 to 9 s, back after 24 to 33 s in 17 of the 20. The other three took 51 and 81 s, the fifth of their round, when
    Kubernetes was late with the worker's network pod, and once 48 s, with a pod that stops slowly. The hold lasted as long.
    No worker went from ready to not ready: it has no static pods, the reason the control plane node did. 15 seconds
    were enough each time (watched for 45 s more).
  - While a reboot runs, a second reboot and a shutdown are not sent (`EARLIER_WRITE`), from the same registration,
    from another one, and after a new start on the same database, and the hold names the first; one write arrived at apid.
  - A worker's "rebooting" lasts one second. A follow that gets no look at it, after a new start of the app in those seconds
    or with the phone's network gone right after the answer, reads "waiting" although the worker is ready again after 10 s,
    and holds the machine for the whole 10 minutes. With the first look made before the network went for 40 s: out of reach,
    settling at the first answer, back after 55 s.
  - The connection cut after the request arrived, and before it did: both "outcome unknown", nothing held, and the next
    confirmation names it. Cut before the TLS handshake of the write: refused as unreachable, which is right, as
    nothing was sent.
  - A shutdown, three times: out of reach after 3 and 13 s, off after 33 to 51 s (the machine had ended after 1 s), still held;
    powered on, back 27 to 30 s later, and free. A pod that takes 60 s to stop delays a shutdown for its 60 s (the
    drain) and a reboot for 20 s (the kubelet's grace period); poctos reads leaving meanwhile.
  - A pod whose disruption budget forbids its eviction delays a shutdown for 5 minutes: Talos gives its drain up then and
    powers off all the same, after 321 s, twice. poctos reads leaving all that time and off after 351 and 371 s, inside the
    hold's 10 minutes. A third run says nothing of the time, since the computer slept in it.
  - The test asserts the times a pod must cost: 18 s of leaving for the reboot, 58 s for the drain, 5 minutes for the pod that
    may not be evicted. What rests on one run each: the 48 s above, and the reboot that no look found out of reach.
  - The control plane node: both writes refused in the plan and in the send (`ETCD_QUORUM`), and nothing arrived.
- Live, the write channel (`LiveWriteChannelTest`), on the same guard and the same cluster: what the
  channel's check decides about attempts that really leave, every write to a worker. Reboot and shutdown leave once and
  end as Talos refused them, two rows in the action log. The endpoint stored with `https://`, a trailing slash, an
  IPv6 literal with and without brackets, written out in full or IPv4-mapped in upper case: admitted. Two endpoints,
  the first cut right after the check allowed its attempt: while that attempt waits for a handshake, a lock or a closed
  window refuses the second attempt (`LAPSED`), and nothing reaches the second endpoint; the app's full lock
  closes the session under it (nothing sent, `SESSION`, since the grace after the close; before it `SESSION_CLOSED`,
  unknown, which the test still accepts until it runs again); without either the second attempt goes out. The
  registration edited after its session opened: another endpoint, port, address of the same node or CA, or one CA
  certificate more, is `SERVER_CHANGED` with its row; the same endpoint and CA written another way send. A second,
  read-only registration of the cluster offers and sends no write, and the writable one still sends. Every
  write asks for the typed hostname today, so the test cannot yet show a stricter registration winning. A relay on the loopback (`[::1]`, and the cut endpoint) copies bytes only, so TLS runs end to end; apid's
  certificate must name `::1`, one patch with no reboot. `LiveCluster.Write.sessions` takes the endpoints to store
  (`recordAs`); the guard judges whatever answers there.

## Persistence

SQLDelight schema v4 under SQLCipher with three tables. `cluster`: id, name, endpoints, nodes, CA PEM, CA SHA-256,
roles, certificate expiry, key algorithm, added at. `action_log` (since 0.6, migration `1.sqm`; the cluster's CA since `3.sqm`, null in older rows): the writes, see "The
action log". `list_sort` (migration `2.sqm`): the sort of a list per cluster, its column's name and
direction, removed with its cluster (`ON DELETE CASCADE`); a row for a cluster that is not stored is not written.
Lists are stored one per line; CHECK constraints keep the values in range. The vault holds one entry per
cluster: the client certificate PEM and the private key PEM. Removing a cluster disposes its session, deletes its
vault entry, then its row, and disposes at last a session that something opened meanwhile: without the row none is opened again,
and no client outlives the removal with the key. Its write window closes before all that, and once more at the end. The app's own
settings are in neither the vault nor the database: see "The app's settings".

### When a key or a file does not open

**What is stored goes only after a proven loss, or when the user says so.** Every other failure is "no answer": it deletes
nothing, changes no file and can be tried again. `KeystoreWrappingKey` decides it for the vault's key and the database's:

| A loss | No answer |
| --- | --- |
| The alias is not there. On Android 11, which says that also when the Keystore's service is gone, after a second look half a second later | Any other error of the Keystore, with whatever type |
| Android's own invalidation: `KeyPermanentlyInvalidatedException`, or the `UnrecoverableKeyException` without a cause that has its message ("User changed or deleted their auth credentials") | Every other `UnrecoverableKeyException`: one with a cause carries an error code of the service, and any other without a cause, such as "Key algorithm unknown", proves nothing (`KeyUnreadableException`) |
| The wrapped key does not open with its Keystore key (`AEADBadTagException`), or its file has the wrong shape | An `IOException` on a file that exists |

Only a use that needs a new key makes one: the vault while its file holds no wrapped key, and the database's key store after a
loss or on a first start. The prompt for the write window uses the vault's key and never makes it. A new key goes into StrongBox,
after one error a second time, and then into the TEE. A missing screen lock is asked of `KeyguardManager`, because Android throws
the same exceptions for it as for a broken service.

**No secure hardware.** A new key that Android reports as software backed is deleted and refused (`InsecureKeystoreException`), for
both keys; only a debuggable build keeps it. That is neither a loss nor "no answer": no try and no reset gives the device other
hardware. So both screens say it in the same words, "This device keeps keys in software only. poctos needs secure hardware to
protect your credentials, so it cannot run here.", and offer nothing to press, neither another try nor a way to delete anything: the
lock screen for the vault's key (`SoftwareKeysOnly`, under the title "poctos cannot run on this device"), the database's screen for its
own (`DatabaseState.Failed.softwareKeys`). Where the text is longer than the window it is one stop of the keyboard, which scrolls it.
The app still asks once per lock, as ever, and so tries again whenever it is opened anew. A key of which
Android does not say where it is, is deleted and refused too, as "no answer", since nobody knows that it is in software.

**The vault** deletes nothing by itself, also after a loss. Its unlock says which case it is, and the lock screen keeps
**Unlock** as the first button, but for a device without secure hardware. **Reset vault** stands below it after a lost key, a damaged file, a reset that did not finish, and
an error of the Keystore or the prompt, which may pass but must not lock the user out for good. A file that gives no answer, a
missing screen lock, a device without secure hardware, too many tries, and a prompt that was cancelled, ran out of time or could
not be shown offer no reset: they say nothing about a key that is lost.

Once the vault is open, the entry of a single cluster can still be missing or not decrypt. Then that cluster's screens say "poctos
cannot read the client key of this cluster. Remove the cluster and import its talosconfig again." (`ClientKeyUnreadable`), with
**Retry**; the other clusters open as before, and neither the entry nor the row is deleted by itself. A vault file that gives no
answer at that moment is no such case and keeps its own sentence, which asks to try again.

**The database** opens as a step after the unlock (`DatabaseGate`), before any screen reads from it, and every row and every
index is read once, so a damaged page is found there. If it fails there is a screen with **Try again**, and each unlock tries
again too. **Start over**, behind a question, is there only when the error is in the database itself: another key, a damaged
file, a migration that fails, or when Android cannot read the key and names no error of its service, since a phone that words
the invalidation in another way would else never get past it. A try that begins takes the question away, and `MayStartOver` is
asked again at the yes, so a database that is opening is never deleted. An error that SQLCipher reports as one of the storage or
the memory offers only **Try again**, also if it never passes: then clearing the app's storage in Android's settings is the way
out. While the database is not open it has no list, not an empty one, so the sweep after the unlock waits and deletes no key. A
migration runs in one transaction, so the old data is whole for a version that can convert it.
When its key is lost, nothing can read it any more, so the list is replaced by an empty one, and Home says so until **OK**. The
vault's entries then belong to no cluster, and the sweep after the unlock takes them.

**A reset** (`ResetApp`, behind both buttons) closes the write windows and the sessions, deletes the database and then the vault.
It reads nothing of either, waits for an import to end, and runs in the app's scope, so neither a turn nor a lock ends it. The log
of the writes goes with the database, so poctos no longer knows of a write that is under way, and a new one is not held back for it.
One that did not finish is told on the lock screen until the next unlock begins, also if a lock came meanwhile.

The process can end between any two steps. What the next start finds:

| Sequence | Ended after | The next start |
| --- | --- | --- |
| First start | the new Keystore key | No key file and no database: makes a new key |
| | the key file | Opens an empty database |
| Lost key | the note `cluster-list-lost` | The old key file is still there, so the loss is proven again and the rest follows |
| | the database | The same |
| | the new Keystore key | The same: the old key file does not open with it |
| | the new key file | Opens an empty database. The note is still there, so Home says it |
| Vault's first unlock | the new Keystore key | No wrapped key in the file: makes a new key |
| | the vault file | Opens |
| Reset | the database | An empty list. The vault still has its entries: they are swept, or if it does not open, the lock screen offers the reset |
| | the database's key file | The same |
| | the database's Keystore key | The same |
| | the vault file | An empty vault, which makes a new key at the unlock |
| | the vault's Keystore key | A first start |

So a new database key never stands beside an old database, and a cluster never stays without its key. Should the process end
within the deletion of the database's own files, its main file went first, and SQLite drops what is left of a journal.

## Test strategy

- Domain and ViewModels in `commonTest` with hand-written fakes (`domain-testing`), no mocking library.
- The gateway in `jvmTest` against `FakeApid`, a real HTTP/2 TLS 1.3 server with an Ed25519 CA generated in the test
  (`TestPki`). `LiveTalosTest` runs against a throwaway cluster only when `POCTOS_IT_TALOSCONFIG` is set.
- Every screen in Roborazzi screenshots at compact, medium and expanded width, light and dark, goldens committed;
  UI behaviour in desktop Compose UI tests; saveable state with `RecreationTester`.
- Android platform code with Robolectric (offline, framework jars verified by Gradle); the vault, the database and
  the lock with instrumented tests on an emulator with a PIN.

## Tech stack

The versions of pock8s (`gradle/libs.versions.toml`): Kotlin, Compose Multiplatform, Metro, SQLDelight with
SQLCipher, kotlinx.coroutines and serialization, Roborazzi, Robolectric, CameraX and ZXing for the QR import (CameraX's camera-core brings two native libraries, `libimage_processing_util_jni.so` and `libsurface_util_jni.so`, for each of the four ABIs, beside SQLCipher's and androidx.graphics's; the first contains libyuv, which has its own entry on the licences screen). talos-kmp from Maven Central, with Wire,
OkHttp and Bouncy Castle, at the version in `gradle/libs.versions.toml`. Releases up to 1.0.0 built it from the talos-kmp tag in
`.github/talos-kmp-ref` (v0.1.1 for poctos 0.1.0, v0.2.0 for 0.1.1, v0.3.1 for 0.2.0 and 0.3.0, v0.4.0 for 0.5.0, v0.4.1 for 0.5.1, v0.4.2 for 0.6.0, v0.7.0 for 0.7.0 and 0.8.0, v0.8.0 for 0.8.1, v1.0.0 for 1.0.0). minSdk 30, targetSdk 37.

## Decided for later versions

`docs/ROADMAP.md` has the versions, the distribution plan and what is left open after
1.0. Nothing in this section is built; each item gets its own section in this spec when it is.

- **The bridges of 0.5** are built on poctos's side: the link to pock8s, QR import and Omni and proxy
  endpoints, see "Open in pock8s", "QR import" and "Omni and proxy endpoints", and released in 0.5.0.
  pock8s's side of the link is released in pock8s 0.4.0.
- **Writes** come in 0.6: reboot and shutdown, and nothing else. Built; see "Writes".
- **After 1.0:** the upgrade; force, the staged upgrade and the power cycle; a write that
  etcd's quorum or the only control plane node would not survive, allowed after a warning; the encrypted
  export and import of the clusters, which would move a setup between an install from
  Google Play and one from GitHub or F-Droid. It is not specified yet.
- **After 1.0 or never:** reset of a machine, and if it ever comes only with the typed hostname and a second
  confirmation; applying or patching a machine config; bootstrap; etcd operations (snapshot, defragmentation,
  removing a member); a Keystore-held Ed25519 key (decision 0001); iOS and desktop apps; signing in
  through Omni.
- **Distribution:** GitHub Releases with Obtainium is the first-class channel. GitHub builds each APK from its signed tag, and the
  maintainer signs it on their own computer (decision 0005). Google Play has it from 1.1.0 on, with signing keys of its own and the same
  package name; the release key is never handed to Google, so there are no updates across Play and the other channels
  ([decision 0003](decisions/0003-google-play-with-its-own-key.md)). F-Droid follows later, without a date, through
  reproducible builds and with the signature of the releases on GitHub.
- **The repository is public** since shortly before v1.0.0. It was private until then.

## Open questions

- Logs: whether to offer the other logs a machine lists (`logIds`) that are not services.
- Writes: an export of the action log.
- A CA bundle's date is its latest certificate's end. If the nodes still serve only the old CA's chain, its end
  matters too; poctos cannot tell from the talosconfig alone.
- Version skew: whether a skew between Talos and Kubernetes should count; today it does not, and every Talos
  difference does, a patch release too.
- The key in a frozen process's memory: a point to discuss after 1.0, with who uses the app. While Android has frozen the app
  in the background, the screen-off and 60-second locks wait for the return ("Security model"), and until then the
  vault's content key and the decrypted client keys stay in the frozen process's memory, until the user returns or
  Android ends the app, however long the phone stays locked. Reading them needs root or a debugger; release builds
  are not debuggable. Is that memory in the threat model, or is the UI lock alone the scope? If it is in, the options
  are a lock about 8 seconds after leaving, or a content key wrapped when the app leaves with a Keystore
  key that needs an unlocked device, with the sessions closed. Until then, the app locks the screen on return
  and the docs say so.
