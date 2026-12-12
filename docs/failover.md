# High availability and failover

The Docker Compose distribution starts one OpenELIS installation. It does not
configure database replication or automatic failover. The former Linux
installer's primary and secondary setup scripts have been retired.

For a single installation, follow the [installation guide](install.md). If your
site requires failover, have your infrastructure team plan and test replication,
promotion of the standby and recovery of the application keys before switching
traffic. A second independent installation starts with its own database and
keys.
