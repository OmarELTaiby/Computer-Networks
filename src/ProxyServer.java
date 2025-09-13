import javax.net.ssl.*;
import java.io.*;
import java.net.Socket;
import java.security.KeyStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A secure SSL Proxy Server that distributes incoming client connections
 * to multiple backend servers using round-robin load balancing.
 */
public class ProxyServer {

    private static final int PROXY_PORT = 8888;

    // Backend server list (default)
    private static String[] backendServers = {"localhost"};
    private static int[] backendPorts = {9001};

    private static AtomicInteger nextServerIndex = new AtomicInteger(0);
    private static ExecutorService threadPool = Executors.newCachedThreadPool();

    public static void main(String[] args) {
        // Optional command-line arguments: backend hosts
        if (args.length > 0) {
            try {
                backendServers = new String[args.length];
                backendPorts = new int[args.length];

                for (int i = 0; i < args.length; i++) {
                    String[] parts = args[i].split(":");
                    if (parts.length != 2) {
                        throw new IllegalArgumentException("Invalid format: " + args[i]);
                    }
                    backendServers[i] = parts[0];
                    backendPorts[i] = Integer.parseInt(parts[1]);
                }
            } catch (Exception e) {
                System.err.println("Failed to parse backend list: " + e.getMessage());
                System.exit(1);
            }
        }

        System.out.println("🔐 Proxy Server running on port " + PROXY_PORT);
        for (int i = 0; i < backendServers.length; i++) {
            System.out.println("   🔁 Backend: " + backendServers[i] + ":" + backendPorts[i]);
        }

        try {
            // Set up TLS context and key material
            SSLContext sslContext = SSLContext.getInstance("TLS");

            KeyStore keyStore = KeyStore.getInstance("JKS");
            keyStore.load(new FileInputStream("proxyserver.jks"), "password".toCharArray());

            KeyManagerFactory kmf = KeyManagerFactory.getInstance("SunX509");
            kmf.init(keyStore, "password".toCharArray());

            sslContext.init(kmf.getKeyManagers(), null, null);

            SSLServerSocketFactory ssf = sslContext.getServerSocketFactory();
            SSLServerSocket serverSocket = (SSLServerSocket) ssf.createServerSocket(PROXY_PORT);

            while (true) {
                SSLSocket clientSocket = (SSLSocket) serverSocket.accept();

                // Round-robin load balancing
                int index = nextServerIndex.getAndUpdate(i -> (i + 1) % backendServers.length);
                String backendHost = backendServers[index];
                int backendPort = backendPorts[index];

                System.out.println("🔀 New connection: forwarding to " + backendHost + ":" + backendPort);

                threadPool.submit(() -> handleClient(clientSocket, backendHost, backendPort));
            }

        } catch (Exception e) {
            System.err.println("ProxyServer exception: " + e.getMessage());
            e.printStackTrace();
        } finally {
            threadPool.shutdown();
        }
    }

    private static void handleClient(SSLSocket clientSocket, String backendHost, int backendPort) {
        try (SSLSocket backendSocket = createBackendSSLSocket(backendHost, backendPort)) {

            // Thread for client → backend
            Thread forward = new Thread(() -> tunnel(clientSocket, backendSocket));
            // Thread for backend → client
            Thread backward = new Thread(() -> tunnel(backendSocket, clientSocket));

            forward.start();
            backward.start();

            forward.join();
            backward.join();

        } catch (Exception e) {
            System.err.println("Error handling client: " + e.getMessage());
        } finally {
            closeQuietly(clientSocket);
        }
        System.out.println("🔌 Connection closed.");
    }

    private static SSLSocket createBackendSSLSocket(String host, int port) throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[]{new SimpleTrustManager()}, null);
        SSLSocketFactory factory = context.getSocketFactory();
        return (SSLSocket) factory.createSocket(host, port);
    }

    private static void tunnel(Socket input, Socket output) {
        try (InputStream in = input.getInputStream(); OutputStream out = output.getOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (IOException ignored) {
        } finally {
            closeQuietly(input);
            closeQuietly(output);
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            if (s != null) s.close();
        } catch (IOException ignored) {
        }
    }

    private static class SimpleTrustManager implements X509TrustManager {
        public void checkClientTrusted(java.security.cert.X509Certificate[] xcs, String string) {}
        public void checkServerTrusted(java.security.cert.X509Certificate[] xcs, String string) {}
        public java.security.cert.X509Certificate[] getAcceptedIssuers() { return null; }
    }
}
