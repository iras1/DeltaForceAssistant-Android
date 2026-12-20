package local.delta.collector;

import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import static java.nio.charset.StandardCharsets.*;

final class Smtp {
    private final InputStream in;
    private final OutputStream out;

    Smtp(InputStream input,OutputStream output) {
        in = new BufferedInputStream(input);
        out = output;
    }

    static boolean domain(String s) {
        String label = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?";
        return s != null && s.length() <= 253 && s.matches(label + "(?:\\." + label + ")*");
    }

    static boolean mailbox(String s) {
        if (s == null || s.length() > 254) return false;
        int i = s.indexOf('@');
        String atom = "[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+";
        return i > 0 && i <= 64 && s.substring(0, i).matches(atom + "(?:\\." + atom + ")*")
                && domain(s.substring(i + 1));
    }

    public static boolean send(String host, int port, String from, String secret,
                               String to, String summary) {
        if (port != 465 || !domain(host) || !mailbox(from) || !mailbox(to)
                || secret == null || secret.isEmpty() || secret.length() > 381
                || secret.getBytes(UTF_8).length > 381 || secret.matches("(?s).*\\p{Cntrl}.*")
                || summary == null || summary.isEmpty() || summary.length() > 1_000_000
                || Thread.currentThread().isInterrupted()) return false;
        try (Socket raw = new Socket()) {
            FutureTask<Boolean> job = new FutureTask<>(() -> {
                if(raw.isClosed())return false;
                raw.connect(new InetSocketAddress(host, port), 10000);
                SSLContext ctx = SSLContext.getInstance("TLS");
                ctx.init(null, null, null);
                try (SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(raw, host, port, true)) {
                    s.setSoTimeout(10000);
                    s.setEnabledProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
                    SSLParameters p = s.getSSLParameters();
                    p.setEndpointIdentificationAlgorithm("HTTPS");
                    s.setSSLParameters(p);
                    s.startHandshake();
                    new Smtp(s.getInputStream(),s.getOutputStream()).submit(s.getLocalAddress(), from, secret, to, summary);
                    return true;
                }
            });
            Thread worker = new Thread(job, "smtp");
            worker.setDaemon(true);
            worker.start();
            try { return job.get(30, TimeUnit.SECONDS); }
            finally { job.cancel(true); }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) { return false; }
    }

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(UTF_8));
    }

    void submit(InetAddress ip, String from, String secret, String to, String text) throws IOException {
        cmd(null, 220);
        String addr = ip.getHostAddress().split("%", 2)[0];
        cmd("EHLO [" + (ip instanceof Inet6Address ? "IPv6:" : "") + addr + "]", 250);
        cmd("AUTH LOGIN", 334);
        cmd(b64(from), 334);
        cmd(b64(secret), 235);
        cmd("MAIL FROM:<" + from + ">", 250);
        cmd("RCPT TO:<" + to + ">", 250);
        cmd("DATA", 354);
        String date = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).format(new Date());
        text = text.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\r\n");
        String body = Base64.getMimeEncoder().encodeToString(text.getBytes(UTF_8));
        cmd("Date: " + date + "\r\nFrom: <" + from + ">\r\nTo: <" + to + ">\r\n"
                + "Subject: =?UTF-8?B?" + b64("特勤处助手通知") + "?=\r\nMIME-Version: 1.0\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n"
                + "Content-Transfer-Encoding: base64\r\n\r\n" + body + "\r\n.", 250);
        try { out.write("QUIT\r\n".getBytes(US_ASCII)); } catch (IOException ignored) {}
    }

    private void cmd(String line, int expected) throws IOException {
        if (line != null) out.write((line + "\r\n").getBytes(US_ASCII));
        for (int n = 0; n < 100; n++) {
            StringBuilder b = new StringBuilder();
            int c;
            while ((c = in.read()) != '\r') {
                if (c < 0 || c == '\n' || b.length() >= 510) throw new IOException();
                b.append((char) c);
            }
            if (n == 0 && line != null && line.startsWith("RCPT TO:") && b.indexOf("251") == 0) expected = 251;
            if (in.read() != '\n' || b.indexOf(String.valueOf(expected)) != 0) throw new IOException();
            if (b.length() == 3 || b.charAt(3) == ' ') return;
            if (b.charAt(3) != '-') throw new IOException();
        }
        throw new IOException();
    }
}
