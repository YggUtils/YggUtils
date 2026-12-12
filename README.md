# YggUtils
[![latest](https://img.shields.io/badge/Latest-v1.1.2-green)](https://github.com/yggutils/yggutils/releases)
[![chat](https://img.shields.io/badge/chat-discord-blue?logo=discord)](https://chat.vuejs.org)

---

YggUtils is a lightweight Java server wrapper that injects [authlib-injector](https://github.com/yushijinhun/authlib-injector) into any Minecraft server's JVM at launch, enabling custom Yggdrasil authentication on hosting environments where you cannot set JVM arguments directly.

## Documentation

To check out docs, visit [yggutils.github.io](https://yggutils.github.io).

## Configuration

On first launch, YggUtils creates `YggUtils.yml` with the following settings:

```yaml
authserver: https://auth.example.com
serverfile: example.jar
autoRestart: false
enableManualLC: false
launchCommand: java -jar example.jar
```

Replace the example authentication server and JAR path with your server's
values. Automatic restart is disabled by default; set `autoRestart: true` to
restart the server after a non-zero exit. A clean exit (code `0`) is never
restarted. Existing configuration files without `autoRestart` keep the safe
default of `false`.

Set `enableManualLC: true` to run `launchCommand` directly instead of YggUtils'
standard Java command with authlib-injector. For example,
`launchCommand: java -Xms2G -Xmx4G -jar server.jar nogui`. Quote arguments
containing spaces. In manual mode, `authserver` and `serverfile` are not
required, and authlib-injector is not downloaded.

With manual launch disabled, YggUtils checks the latest release of
[authlib-injector](https://github.com/yushijinhun/authlib-injector) at startup
and downloads its matching JAR when the cached version is out of date. If
GitHub is temporarily unavailable, an already cached JAR can still be used.
