import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.net.*;
import java.io.*;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;

/** JDK 21+. One bounded, independently clocked FIFO in each direction. */
class BatchServer {
    record Packet(byte[] data, long due) {}
    static final String HOST = "127.0.0.1";

    static void relay(Socket src, Socket dst, long delay) {
        var queue = new ArrayBlockingQueue<Packet>(128);
        var reader = Thread.startVirtualThread(() -> {
            try {
                byte[] buf = new byte[65536];
                var in = src.getInputStream();
                for (int n; (n = in.read(buf)) >= 0; )
                    queue.put(new Packet(Arrays.copyOf(buf, n), System.nanoTime() + delay));
            } catch (IOException | InterruptedException ignored) {
            } finally {
                try { queue.put(new Packet(null, 0)); } catch (InterruptedException ignored) {}
            }
        });
        Thread.startVirtualThread(() -> {
            try {
                var out = dst.getOutputStream();
                while (true) {
                    Packet p = queue.take();
                    if (p.data == null) break;
                    TimeUnit.NANOSECONDS.sleep(p.due - System.nanoTime());
                    out.write(p.data);
                }
                dst.shutdownOutput();
            } catch (IOException | InterruptedException ignored) {
                reader.interrupt();
                try { src.close(); dst.close(); } catch (IOException ignoredClose) {}
            } finally {
                if (src.isOutputShutdown()) {
                    try { src.close(); dst.close(); } catch (IOException ignored) {}
                }
            }
        });
    }

    static ServerSocket proxy(int port, long delay) throws IOException {
        var listener = new ServerSocket(0, 16, InetAddress.getByName(HOST));
        Thread.startVirtualThread(() -> {
            try {
                while (!listener.isClosed()) {
                    var a = listener.accept();
                    var b = new Socket(HOST, port);
                    a.setTcpNoDelay(true);
                    b.setTcpNoDelay(true);
                    relay(a, b, delay);
                    relay(b, a, delay);
                }
            } catch (IOException e) {
                if (!listener.isClosed()) e.printStackTrace();
            }
        });
        return listener;
    }

    static void calibrate(long delay) throws IOException {
        try (var echo = new ServerSocket(0, 1, InetAddress.getByName(HOST));
             var link = proxy(echo.getLocalPort(), delay);
             var from = new Socket(HOST, link.getLocalPort());
             var to = echo.accept()) {
            double[] samples = new double[11];
            for (int i = 0; i < samples.length; i++) {
                long start = System.nanoTime();
                from.getOutputStream().write(i);
                to.getOutputStream().write(to.getInputStream().read());
                if (from.getInputStream().read() != i) throw new IOException();
                samples[i] = (System.nanoTime() - start) / 1e6;
            }
            Arrays.sort(samples);
            System.out.println("Host proxy median RTT (ms) " + samples[5]);
        }
    }

    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]).toRealPath();
        var password = UUID.randomUUID().toString();
        long delay = 50_000_000L;
        calibrate(delay);
        var ssh = SshServer.setUpDefaultServer();
        ssh.setHost(HOST);
        ssh.setPort(0);
        var keys = new SimpleGeneratorHostKeyProvider();
        keys.setAlgorithm("EC");
        ssh.setKeyPairProvider(keys);
        ssh.setFileSystemFactory(new VirtualFileSystemFactory(root.resolve("books")));
        ssh.setSubsystemFactories(List.of(new SftpSubsystemFactory.Builder().build()));
        var sessions = new AtomicInteger();
        ssh.setPasswordAuthenticator((user, secret, session) -> {
            if (!user.equals("reader") || !password.equals(secret)) return false;
            sessions.incrementAndGet();
            return true;
        });
        ssh.setForwardingFilter(org.apache.sshd.server.forward.RejectAllForwardingFilter.INSTANCE);
        boolean createdPassword = false;
        try {
            ssh.start();
            try (var link = proxy(ssh.getPort(), delay)) {
                var fp = KeyUtils.getFingerPrint(keys.loadKeys(null).iterator().next().getPublic());
                Files.writeString(root.resolve("password"), password, StandardOpenOption.CREATE_NEW);
                createdPassword = true;
                Files.writeString(root.resolve("fingerprint"), fp);
                Files.writeString(root.resolve("port"), String.valueOf(link.getLocalPort()));
                System.out.println("Proxy " + link.getLocalPort());
                long until = System.nanoTime() + TimeUnit.HOURS.toNanos(3);
                int last = -1;
                while (System.nanoTime() < until && !Files.exists(root.resolve("stop"))) {
                    int count = sessions.get();
                    if (count != last) {
                        Files.writeString(root.resolve("logins"), Integer.toString(count));
                        last = count;
                    }
                    Thread.sleep(250);
                }
            }
        } finally {
            ssh.stop(true);
            if (createdPassword) Files.deleteIfExists(root.resolve("password"));
            System.out.println("Server closed, logins " + sessions.get());
        }
    }
}
