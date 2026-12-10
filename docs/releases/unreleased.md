<!--
  Draft for the next release. Rename to v<version>.md when the release is cut; the site and the release workflow read
  only v*.md.
-->

## Under the hood

- Only the confirmation sheet can make a confirmation, and the compiler now proves it: code outside the design
  system's sheet that tried to make a held or typed confirmation, to skip the hold or the typing, no longer compiles,
  and a build check compiles such attempts in a feature and requires the compiler to refuse each one.
- The architecture checks now refuse a suppressed compiler warning whose name is not written in capitals, which the
  compiler matched anyway without the error the build expected, and platform-specific type aliases outside the core,
  which could have stood in for a confirmation. A build check's forgery that forgets to name its expected error now
  fails instead of passing as a control.
