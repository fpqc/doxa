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
        var received = new java.util.concurrent.atomic.AtomicLong();
        var sent = new java.util.concurrent.atomic.AtomicLong();
        var reader = Thread.ofPlatform().daemon().start(() -> {
            try {
                byte[] buf = new byte[16384];
                var in = src.getInputStream();
                long nanosPerByte = Long.getLong("benchmark.nanosPerByte", 0L);
                long due = 0;
                for (int n; (n = in.read(buf)) >= 0; ) {
                    received.addAndGet(n);
                    due = Math.max(due, System.nanoTime() + delay) + n * nanosPerByte;
                    queue.put(new Packet(Arrays.copyOf(buf, n), due));
                }
            } catch (IOException | InterruptedException ignored) {
            } finally {
                try { queue.put(new Packet(null, 0)); } catch (InterruptedException ignored) {}
            }
        });
        var writer = Thread.ofPlatform().daemon().start(() -> {
            try {
                var out = dst.getOutputStream();
                while (true) {
                    Packet p = queue.take();
                    if (p.data == null) break;
                    TimeUnit.NANOSECONDS.sleep(p.due - System.nanoTime());
                    out.write(p.data);
                    sent.addAndGet(p.data.length);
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
        if (Boolean.getBoolean("benchmark.trace")) Thread.startVirtualThread(() -> {
            try {
                while (writer.isAlive()) {
                    Thread.sleep(1000);
                    System.out.printf("%d %d -> %d read=%d wrote=%d pending=%d%n",
                        System.currentTimeMillis(), src.getPort(), dst.getPort(), received.get(), sent.get(), queue.size());
                }
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
    }

    static ServerSocket proxy(int port, long delay) throws IOException {
        var listener = new ServerSocket(0, 16, InetAddress.getByName(HOST));
        Thread.ofPlatform().daemon().start(() -> {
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

    static final class Payload {
        static final byte[] DATA = new byte[122735993];
        static { new Random(253L).nextBytes(DATA); }
        static void send(OutputStream out) throws IOException {
            for (int i = 0; i < DATA.length; i += 16384)
                out.write(DATA, i, Math.min(16384, DATA.length - i));
            out.flush();
        }
    }

    static ServerSocket throughput(Path root) throws Exception {
        if (!Boolean.getBoolean("benchmark.throughput")) return null;
        var digest = java.security.MessageDigest.getInstance("SHA-256").digest(Payload.DATA);
        Files.writeString(root.resolve("digest"), Base64.getEncoder().encodeToString(digest));
        var listener = new ServerSocket(0, 1, InetAddress.getByName(HOST));
        Files.writeString(root.resolve("tcp"), String.valueOf(listener.getLocalPort()));
        Thread.startVirtualThread(() -> {
            while (!listener.isClosed()) {
                try (var client = listener.accept()) {
                    client.setTcpNoDelay(true);
                    Payload.send(client.getOutputStream());
                } catch (IOException e) {
                    if (!listener.isClosed()) e.printStackTrace();
                }
            }
        });
        return listener;
    }

    // An explicit test-only allowlist. Never pass SSH input to a shell.
    static final class TarCommand implements org.apache.sshd.server.command.Command {
        static final String PREFIX = "IFS= read -r root && cd \"$root\" && ";
        static final String TAR = "tar --format=ustar --no-recursion ";
        final Path root;
        final Path tar;
        final String command;
        InputStream in;
        OutputStream out;
        org.apache.sshd.server.ExitCallback exit;
        volatile Process process;
        Thread task;

        TarCommand(Path root, Path tar, String command) {
            this.root = root;
            this.tar = tar;
            this.command = command;
        }
        public void setInputStream(InputStream value) { in = value; }
        public void setOutputStream(OutputStream value) { out = value; }
        public void setErrorStream(OutputStream value) {}
        public void setExitCallback(org.apache.sshd.server.ExitCallback value) { exit = value; }
        public void start(org.apache.sshd.server.channel.ChannelSession session, org.apache.sshd.server.Environment env) {
            task = Thread.startVirtualThread(() -> {
                int status = 1;
                try { status = run(); }
                catch (Exception e) { e.printStackTrace(); }
                finally { exit.onExit(status); }
            });
        }
        public void destroy(org.apache.sshd.server.channel.ChannelSession session) {
            if (task != null) task.interrupt();
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
        int sendFile(Path binary) throws Exception {
            var dir = root.resolve("books");
            if (!Files.isRegularFile(dir.resolve("fixture.epub"), LinkOption.NOFOLLOW_LINKS)) return 1;
            process = new ProcessBuilder(binary.toString(), "-f", "fixture.epub")
                .directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            var sender = process;
            var responses = Thread.ofPlatform().daemon().start(() -> {
                try (var stdin = sender.getOutputStream()) {
                    for (int i = 0; i < 3; i++) {
                        if (in.read() != 0) throw new IOException("Expected SCP acknowledgement");
                        stdin.write(0);
                        stdin.flush();
                    }
                } catch (IOException e) { sender.destroyForcibly(); }
            });
            try (var stdout = sender.getInputStream()) {
                byte[] buf = new byte[16384];
                for (int n; (n = stdout.read(buf)) >= 0; ) {
                    out.write(buf, 0, n);
                    out.flush();
                }
            }
            responses.join();
            return sender.waitFor();
        }
        int run() throws Exception {
            String scp = System.getProperty("benchmark.scp");
            if (scp != null && command.equals("scp -f fixture.epub")) {
                return sendFile(Path.of(scp).toRealPath());
            }
            if (command.equals("doxa-benchmark-file") && Boolean.getBoolean("benchmark.file")) {
                var file = root.resolve("books/fixture.epub");
                try (var source = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                    source.transferTo(out);
                    out.flush();
                }
                return 0;
            }
            if (command.equals("doxa-benchmark-bytes") && Boolean.getBoolean("benchmark.throughput")) {
                Payload.send(out);
                return 0;
            }
            var dir = root.resolve("books/batch");
            var input = in.readNBytes(65536);
            for (String flag : List.of("-cf", "-czf")) {
                String prefix = PREFIX + TAR + flag;
                boolean probe = command.equals(prefix + " /dev/null -T /dev/null && cat doxa-v2/library.json");
                if (!probe && !command.equals(prefix + " - -T -")) continue;
                StringBuilder list = new StringBuilder();
                if (!probe) for (String id : Files.readAllLines(root.resolve("batch.ids"))) {
                    if (!id.matches("[0-9a-f]{64}")) return 1;
                    list.append("doxa-v2/objects/").append(id, 0, 2).append('/').append(id.substring(2)).append('\n');
                }
                if (!Arrays.equals(input, ("/batch\n" + list).getBytes(java.nio.charset.StandardCharsets.UTF_8))) return 1;
                var pb = new ProcessBuilder(tar.toString(), "--format=ustar", "--no-recursion", flag,
                    probe ? "/dev/null" : "-", "-T", probe ? "/dev/null" : "-");
                pb.environment().put("PATH", tar.getParent() + File.pathSeparator + System.getenv("PATH"));
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                process = pb.directory(dir.toFile()).start();
                var sender = Thread.startVirtualThread(() -> {
                    try (var stream = process.getOutputStream()) {
                        stream.write(list.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    } catch (IOException e) { process.destroyForcibly(); }
                });
                long bytes = 0;
                byte[] buffer = new byte[16384];
                try (var stdout = process.getInputStream()) {
                    for (int n; (n = stdout.read(buffer)) >= 0; ) {
                        out.write(buffer, 0, n);
                        out.flush();
                        bytes += n;
                    }
                } finally {
                    System.out.println("Sent " + bytes + " tar bytes");
                }
                sender.join();
                int status = process.waitFor();
                if (probe && status == 0) Files.copy(dir.resolve("doxa-v2/library.json"), out);
                out.flush();
                System.out.println(flag + " probe=" + probe + " bytes=" + bytes + " exit=" + status);
                return status;
            }
            return 1;
        }
    }

    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]).toRealPath();
        var password = UUID.randomUUID().toString();
        long delay = TimeUnit.MILLISECONDS.toNanos(Long.getLong("benchmark.oneWayMs", 50L));
        calibrate(delay);
        var ssh = SshServer.setUpDefaultServer();
        ssh.setHost(HOST);
        ssh.setPort(0);
        var keys = new SimpleGeneratorHostKeyProvider();
        keys.setAlgorithm("EC");
        ssh.setKeyPairProvider(keys);
        ssh.setFileSystemFactory(new VirtualFileSystemFactory(root.resolve("books")));
        ssh.setSubsystemFactories(List.of(new SftpSubsystemFactory.Builder().build()));
        if (args.length == 2) {
            var tar = Path.of(args[1]).toRealPath();
            ssh.setCommandFactory((channel, command) -> new TarCommand(root, tar, command));
        }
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
            try (var raw = throughput(root); var link = proxy(ssh.getPort(), delay)) {
                var fp = KeyUtils.getFingerPrint(keys.loadKeys(null).iterator().next().getPublic());
                Files.writeString(root.resolve("password"), password, StandardOpenOption.CREATE_NEW);
                createdPassword = true;
                Files.writeString(root.resolve("fingerprint"), fp);
                Files.writeString(root.resolve("port"), String.valueOf(link.getLocalPort()));
                Files.writeString(root.resolve("direct"), String.valueOf(ssh.getPort()));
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
