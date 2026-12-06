---
title: poctos
layout: hextra-home
description: A read-only browser for Talos Linux clusters on Android. Members, machine status, services and etcd, with a read-only certificate and a strict security model.
---

{{< hextra/hero-badge link="/releases/v0.1.0/" >}}
  Version {{< version >}}: read the release notes
{{< /hextra/hero-badge >}}

<div class="hx:mt-6 hx:mb-6">
{{< hextra/hero-headline >}}
  Your Talos machines on your phone,&nbsp;<br class="hx:sm:block hx:hidden" />read-only
{{< /hextra/hero-headline >}}
</div>

<div class="hx:mb-8">
{{< hextra/hero-subtitle >}}
  poctos is an open source browser for Talos Linux clusters on Android.&nbsp;<br class="hx:sm:block hx:hidden" />Members, status, services and etcd, straight from the Talos API.
{{< /hextra/hero-subtitle >}}
</div>

<div class="hx:mb-4 hx:flex hx:flex-wrap hx:gap-3">
{{< hextra/hero-button text="Get it on GitHub Releases" link="https://github.com/johnnycube/poctos/releases/latest" >}}
{{< hextra/hero-button text="Install with Obtainium" link="/docs/install/#obtainium" style="background: transparent; color: inherit; border: 1px solid currentColor;" >}}
</div>

<p class="poctos-status">
  <strong>Status:</strong> poctos {{< version >}} is a read-only browser. It reads Talos machines through their API
  (apid) and never changes them. It runs on Android 11 and newer only; there is no iOS, desktop or web app yet.
  <a class="hx:underline" href="/docs/">Read the guide</a>.
</p>

<div class="hx:mt-12 hx:mb-4">
<h2 class="hx:text-2xl hx:font-semibold">Why poctos</h2>
<p class="hx:mt-2 hx:text-gray-600 hx:dark:text-gray-400">
  poctos is the sibling of <a class="hx:underline" href="https://pock8s.johanneskueber.com">pock8s</a>, with the same
  security model and the same design: pock8s looks at Kubernetes, poctos looks at the Talos machines underneath.
  When a node is in trouble, you want to see it from your phone without carrying a key that could wipe the cluster.
</p>
</div>

{{< hextra/feature-grid cols="2" >}}
  {{< hextra/feature-card
    title="Read-only, by design"
    icon="eye"
    link="/docs/add-cluster/#create-a-read-only-talosconfig"
    subtitle="The app has no write call of the Talos API at all. So a certificate with the `os:reader` role is all it needs, and the import recommends one. An admin talosconfig still imports, after a visible warning."
  >}}
  {{< hextra/feature-card
    title="Every machine, its own status"
    icon="server"
    link="/docs/members/"
    subtitle="The members from discovery, each asked for its own status. A machine shows its stage and unmet conditions, Talos version, memory and load, its services with unhealthy ones on top, and etcd on control plane nodes."
  >}}
  {{< hextra/feature-card
    title="Nothing hidden"
    icon="status-online"
    link="/docs/machine/"
    subtitle="Each part of a screen is its own call. A node that cannot be reached or a call your certificate may not make shows its failure in its place; the other parts still show."
  >}}
  {{< hextra/feature-card
    title="Security model"
    icon="shield-check"
    link="/security/"
    subtitle="Mutual TLS 1.3 with the talosconfig's CA as the only trust anchor. The client key in a vault behind strong biometrics or the device credential, an encrypted database, an app lock, screenshots blocked. No account, no analytics, no crash upload."
  >}}
{{< /hextra/feature-grid >}}

<div class="hx:mt-12 hx:mb-2">
<h2 class="hx:text-2xl hx:font-semibold">Screenshots</h2>
<p class="hx:mt-2 hx:text-gray-600 hx:dark:text-gray-400">From the app's screenshot tests, with made-up clusters. Scroll sideways for more.</p>
</div>

{{< screenshot-strip >}}
{{< screenshot src="feature-machines/members/compact-dark.png" alt="Machines of a cluster: three control plane nodes and two workers, each with address, Talos version and its own status: Ready, a node that cannot be reached, Asking, and a warning that kubelet is not healthy" caption="Members, each with its own status" >}}
{{< screenshot src="feature-machines/machine-control-plane/compact-dark.png" alt="A control plane machine: Running and ready, version v1.14.7, memory 2.1 GiB of 4.0 GiB used and load averages, eight running services, and etcd with this member following the leader" caption="A control plane machine" >}}
{{< screenshot src="feature-machines/machine-worker-trouble/compact-dark.png" alt="A worker with a warning waiting for nodeReady, a memory part refused because the certificate's roles do not allow it, and a failed kubelet health check on top of the services" caption="Trouble on top, failures in place" >}}
{{< screenshot src="feature-clusters/add-review-reader/compact-dark.png" alt="Review before import of an os:reader context: Recommended, this certificate can only read; endpoints, nodes, the CA fingerprint, the certificate, its expiry and the Ed25519 key" caption="Review before import" >}}
{{< screenshot src="feature-clusters/add-source/compact-light.png" alt="Add a Talos cluster in the light theme: the advice to use a read-only certificate with the talosctl command, Open file and Paste from clipboard" caption="Import, light theme" >}}
{{< screenshot src="feature-shell/home/compact-dark.png" alt="Clusters on Home: basement can change machines, edge-admin can reset the cluster and has an expired certificate, homelab is read-only" caption="Home with the role of each certificate" >}}
{{< screenshot src="feature-shell/home/expanded-dark.png" alt="Tablet layout with a rail of clusters on the left and the cluster list with endpoints" caption="Tablet: the rail" >}}
{{< screenshot src="feature-machines/members-selected/medium-light.png" alt="Member list on a medium window in the light theme with the selected worker highlighted" caption="Medium window, light theme" >}}
{{< /screenshot-strip >}}

<div class="hx:mt-12 hx:mb-2">
<h2 class="hx:text-2xl hx:font-semibold">Not yet</h2>
</div>

<div class="poctos-list hx:max-w-3xl hx:text-gray-700 hx:dark:text-gray-300">

- No logs and no dmesg.
- No writes of any kind: no reboot, upgrade, reset or apply config.
- No QR import, and no Kubernetes view; that is what pock8s is for.
- Android only. No Play Store or F-Droid listing; the APK is attached to each GitHub Release.

</div>
