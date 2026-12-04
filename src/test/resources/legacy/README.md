# Legacy backup fixture

`paper-1.21.11-backup.yml` was generated on Paper `1.21.11-132-c5eb079` by the UltiBackup 2.0.0 `BackupContent` from commit `d689b69` (UltiTools-API 6.x). A test plugin populated Paper item stacks, supplied them to `BackupContent.fromPlayer` with armor, ender chest and experience enabled, and wrote the file with `BackupContent.saveToFile`.

The unmodified file's SHA-256 is `5f4669de42e3f3e420c1c0fbc02477b75e2a2b96e380046b66fed393eaa76714`. `UltiBackupServerIT` restores this fixture through the packaged module using real Paper's item codec; a test player adapter records the inventory and experience changes without a connected client.
