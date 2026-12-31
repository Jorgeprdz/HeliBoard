// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings;
import java.io.*;
import java.net.URI;
import java.security.*;
import java.util.Locale;
import java.util.concurrent.CancellationException;

public final class UpdatePolicy {
    public final String url, digest, notes;
    public final long version, size;
    private UpdatePolicy(String[] fields) {
        version = Long.parseLong(fields[2]);
        url = fields[3];
        size = Long.parseLong(fields[4]);
        digest = fields[5];
        notes = fields[6];
    }
    public static UpdatePolicy verify(byte[] payload, byte[] signature, PublicKey key,
            String app, long installed, String origin) throws GeneralSecurityException {
        if (payload.length > 16384) throw new SecurityException();
        Signature check = Signature.getInstance("SHA256withRSA");
        check.initVerify(key);
        check.update(payload);
        if (!check.verify(signature)) throw new SecurityException("Firma inválida");
        String[] fields = new String(payload, java.nio.charset.StandardCharsets.UTF_8).split("\n",-1);
        if (fields.length != 7 || !"TACTIC1".equals(fields[0]) || !app.equals(fields[1]))
            throw new SecurityException("Paquete incompatible");
        UpdatePolicy p = new UpdatePolicy(fields);
        URI uri = URI.create(p.url), base = URI.create(origin);
        if (!"https".equals(uri.getScheme()) || !"https".equals(base.getScheme())
                || uri.getHost()==null || !uri.getHost().equals(base.getHost())
                || uri.getPort()!=base.getPort() || uri.getUserInfo()!=null || uri.getFragment()!=null
                || p.size < 1 || p.size > 268435456 || !p.digest.matches("[0-9a-f]{64}")
                || p.version < installed) throw new SecurityException("Actualización incompatible");
        return p;
    }
    public interface Progress { boolean keepGoing(long bytes); }
    public void download(InputStream in, OutputStream out, long free, long installed, Progress progress)
            throws IOException, GeneralSecurityException {
        if (version <= installed) throw new SecurityException("Versión anterior o actual");
        if (free < size + 1048576L) throw new IOException("Espacio insuficiente");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[32768];
        long total = 0;
        int n;
        while ((n=in.read(buffer))!=-1) {
            total += n;
            if (total > size) throw new SecurityException();
            if (!progress.keepGoing(total)) throw new CancellationException();
            md.update(buffer,0,n);
            out.write(buffer,0,n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format(Locale.ROOT,"%02x",b&255));
        if (total!=size || !digest.contentEquals(hex)) throw new SecurityException("Archivo alterado o incompleto");
    }
}
