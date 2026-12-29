# Telemetry guide

Commit `60103f5d8` added [TELEMETRY-OFF.md](../TELEMETRY-OFF.md). It documents
the privacy setting, the environment variables used at server startup and the
log check that confirms the selected tier. Native mobile settings are separate.

This commit only adds instructions. A new checkout uses upstream defaults until
the operator applies the settings. When upgrading, check the variable names
against the server configuration and verify the startup log again.
