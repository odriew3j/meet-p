# Deployment

Browsers allow camera and microphone only on HTTPS or `localhost`. For the three-device test you need one of the options below.

## A. LAN test with a trusted local certificate (recommended for the course)

1. Install [mkcert](https://github.com/FiloSottile/mkcert), then run `mkcert -install`.
2. In the project root, create a certificate for the server IP (example):
   ```bat
   mkcert 192.168.1.10
   ```
3. Run the server with TLS (cmd):
   ```bat
   set MEETP_TLS_CERT=192.168.1.10.pem
   set MEETP_TLS_KEY=192.168.1.10-key.pem
   python -m meetp.server
   ```
4. Allow the port in the Windows firewall (admin cmd):
   ```bat
   netsh advfirewall firewall add rule name="Meet-P" dir=in action=allow protocol=TCP localport=8765
   ```
5. Open `https://192.168.1.10:8765` on every device. Other devices must trust the mkcert root CA: copy `rootCA.pem` from the folder shown by `mkcert -CAROOT` and install it on them. Without that, the browser shows a certificate warning; accepting it once also works on most devices.

Alternative without certificates: in Chrome on each client open `chrome://flags/#unsafely-treat-insecure-origin-as-secure`, add `http://192.168.1.10:8765`, enable and relaunch. Use this only for testing.

Never commit `*.pem` files.

## B. Docker with the certificate

```bash
docker build -t meet-p .
docker run -p 8765:8765 -v "$PWD:/certs:ro" \
  -e MEETP_TLS_CERT=/certs/192.168.1.10.pem -e MEETP_TLS_KEY=/certs/192.168.1.10-key.pem meet-p
```

## C. Public server with automatic HTTPS (Caddy)

Needs a domain name pointing to the server and ports 80 and 443 open.

1. Put your domain in `Caddyfile`.
2. Run `docker compose up -d --build`.
3. Open `https://your-domain`. Caddy obtains the certificate and proxies WebSocket traffic to the `meetp` container (plain `ws` inside the Docker network).

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `MEETP_HOST` | `0.0.0.0` | listen address |
| `MEETP_PORT` | `8765` | listen port |
| `MEETP_CAPACITY` | `8` | max members per room (minimum 4) |
| `MEETP_TLS_CERT`, `MEETP_TLS_KEY` | unset | enable HTTPS/WSS |
