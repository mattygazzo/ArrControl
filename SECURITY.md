# Security Policy

## Reporting a vulnerability

Please **do not open a public issue** for security problems.

Use GitHub's private reporting instead: go to the **Security** tab of this repository and click **Report a vulnerability**. The report is visible only to the maintainer.

This is a hobby project maintained in spare time: reports are welcome and will be looked at, but there is no guaranteed response time.

## Supported versions

Only the latest release receives fixes.

## Automated checks

- **CodeQL** analyzes the source code on every change and once a week.
- **Dependabot** alerts are enabled for known vulnerabilities in the libraries the app uses.
- **Secret scanning** with push protection prevents credentials from being committed.

## Known, intentional behavior

These are design choices for an app that talks to servers on your home network. Automated scanners may flag them.

- **Plain HTTP is allowed.** Most self-hosted services on a home network run without HTTPS, so the app permits unencrypted connections. Use HTTPS or a VPN if your services are reachable from outside your home.
- **"Ignore self-signed certificate" option.** Off by default and set per service. When you turn it on for a service, the app accepts any certificate from that server, which is needed for self-signed certificates but removes protection against man-in-the-middle attacks. Only use it on networks you trust.
- **User-installed certificates are trusted**, so you can add your own certificate authority on the phone instead of using the option above.
- **Exported configuration files contain API keys in plain text.** The app warns about this before you export; keep the file safe.

## What the app does with your data

- Credentials are stored on the device, encrypted with the Android Keystore.
- The app connects only to the servers you configure (and to your LG TV, if you set one up). The only external service it contacts is TMDB's image server (`image.tmdb.org`), to load posters for titles shown by Seerr. Trailers open in YouTube or your browser.
- There are no analytics, ads or trackers.
