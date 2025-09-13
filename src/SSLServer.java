// Import SSL classes for secure communication
import javax.net.ssl.*;

// Import for reading keystore file from disk
import java.io.FileInputStream;

// Import for managing the keystore (holds certificates/keys)
import java.security.KeyStore;

// Import for storing client handlers in a thread-safe way
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// Import for creating and managing a thread pool
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SSLServer is a secure chat server that accepts SSL-encrypted client connections.
 * It supports multiple concurrent clients and uses a thread pool to handle requests efficiently.
 */
public class SSLServer {

    // Thread-safe list that stores all currently connected clients
    public static List<SSLClientHandler> clientHandlers = new CopyOnWriteArrayList<>();

    // Number of threads available in the fixed thread pool
    private static final int THREAD_POOL_SIZE = 50;

    public static void main(String[] args) {
        // The server listens on port 9001 (used by the proxy to forward client requests)
        int port = 9001;

        // Create a fixed-size thread pool for handling client threads efficiently
        ExecutorService threadPool = Executors.newFixedThreadPool(THREAD_POOL_SIZE);

        try {
            // Create an SSLContext object using the TLS protocol
            SSLContext context = SSLContext.getInstance("TLS");

            // Load the Java KeyStore (JKS) from a file that contains the server's private key and certificate
            KeyStore ks = KeyStore.getInstance("JKS");
            ks.load(new FileInputStream("server.jks"), "password".toCharArray());

            // Set up the key manager factory with the keystore and password
            KeyManagerFactory kmf = KeyManagerFactory.getInstance("SunX509");
            kmf.init(ks, "password".toCharArray());

            // Initialize the SSLContext with key managers from the keystore (no trust managers used here)
            context.init(kmf.getKeyManagers(), null, null);

            // Create an SSLServerSocketFactory from the initialized SSL context
            SSLServerSocketFactory ssf = context.getServerSocketFactory();

            // Create a secure server socket listening on the specified port (9001)
            SSLServerSocket serverSocket = (SSLServerSocket) ssf.createServerSocket(port);

            // Log message indicating the server is up and running behind the proxy
            System.out.println("🔒 SSL Chat Server behind proxy, running on port " + port);

            // Server runs indefinitely, accepting new clients in a loop
            while (true) {
                // Wait for a new secure client connection (blocks until connected)
                SSLSocket clientSocket = (SSLSocket) serverSocket.accept();

                // Create a new handler for this connected client
                SSLClientHandler handler = new SSLClientHandler(clientSocket);

                // Add this handler to the list of active clients
                clientHandlers.add(handler);

                // Submit the handler to the thread pool to process messages in parallel
                threadPool.submit(handler);
            }
        } catch (Exception e) {
            // Catch and print any exception (e.g., SSL, IO, etc.)
            e.printStackTrace();
        } finally {
            // Ensure the thread pool shuts down gracefully when server terminates
            threadPool.shutdown();
        }
    }

    /**
     * Broadcasts a message to all connected clients except the one who sent it.
     *
     * @param message The message to send
     * @param sender  The client that sent the message (will be excluded from receiving it)
     */
    public static void broadcast(String message, SSLClientHandler sender) {
        for (SSLClientHandler client : clientHandlers) {
            // Skip the sender; send to all other clients
            if (client != sender) {
                client.sendMessage(message);
            }
        }
    }
}
