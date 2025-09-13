import javax.net.ssl.*;                    // For creating secure SSL sockets
import java.io.*;                          // For input/output streams and file handling
import java.security.KeyStore;            // For managing certificates (not used directly here)
import java.util.Scanner;                 // For reading user input
import org.json.JSONObject;               // For creating and parsing JSON messages

/**
 * SSLClient connects to a secure chat proxy server using SSL sockets.
 * It supports message exchange, listing users, and file transfer operations.
 */
public class SSLClient {
    // Proxy server connection details
    private static final int PORT = 8888; // Port of the proxy server
    private static final String HOST = "localhost"; // Hostname of the server (localhost for local testing)

    // Socket and I/O streams
    private SSLSocket socket;            // SSL socket used to securely communicate with server
    private BufferedReader in;           // For reading data from server
    private PrintWriter out;             // For sending data to server
    private Scanner scanner;             // For reading input from the user

    // Constructor initializes the Scanner for user input
    public SSLClient() {
        scanner = new Scanner(System.in);
    }

    /**
     * Starts the SSL client by:
     * - Initializing the SSL context
     * - Connecting to the proxy server
     * - Handling nickname registration
     * - Starting a background thread to listen to server messages
     * - Entering a loop to process user input
     */
    public void start() {
        try {
            // Create an SSL context with TLS protocol
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{new SimpleTrustManager()}, null); // Trust all certificates

            // Create an SSL socket and connect to the proxy server
            SSLSocketFactory factory = sslContext.getSocketFactory();
            socket = (SSLSocket) factory.createSocket(HOST, PORT);

            // Set up input/output streams to communicate with server
            // BufferedReader to read messages from the server
            //socket.getInputStream(): gets raw input bytes from the server.
            //new InputStreamReader(...): converts bytes to characters.
            //serverIn will read text lines sent from the server.
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));

            // PrintWriter to send messages to the server
            //socket.getOutputStream(): output bytes stream to server.
            // PrintWriter: allows writing text to socket.
            //true enables autoFlush so output buffer flushes automatically on println.data is immediately sent over the network instead of waiting

            out = new PrintWriter(socket.getOutputStream(), true);

            // Request and send user nickname
            System.out.println(in.readLine());        // Server asks for nickname
            String nickname = scanner.nextLine();     // User enters nickname
            out.println(nickname);                    // Send to server
            System.out.println(in.readLine());        // Server responds with confirmation

            // Start a background thread to handle server messages
            Thread listener = new Thread(this::listenServerMessages);
            listener.setDaemon(true); // Terminates when main thread exits
            listener.start();

            // Main loop to send messages or commands
            while (true) {
                System.out.print("\n📨 Recipient (all / nickname / /list / /file): ");
                String recipient = scanner.nextLine();

                if (recipient.equalsIgnoreCase("/list")) {
                    // Send /list command to request online users
                    out.println("/list");
                    continue;
                }
                if (recipient.equalsIgnoreCase("/file")) {
                    // Trigger file transfer logic
                    sendFile(nickname);
                    continue;
                }

                // Prompt user for message content
                System.out.print("✏️ Message: ");
                String content = scanner.nextLine();

                // Create and send JSON message to server
                JSONObject json = new JSONObject();
                json.put("sender", nickname);
                json.put("recipient", recipient);
                json.put("content", content);

                out.println(json.toString()); // Send JSON to server
            }

        } catch (Exception e) {
            System.err.println("Client error: " + e.getMessage());
        }
    }

    /**
     * Background thread function that listens for messages from the server.
     * Automatically handles file upload signal when server sends "READY_TO_RECEIVE".
     */
    private void listenServerMessages() {
        try {
            String serverMsg;
            while ((serverMsg = in.readLine()) != null) {
                System.out.println(serverMsg); // Print server message to user

                // If server requests file upload, send file bytes
                if ("READY_TO_RECEIVE".equals(serverMsg)) {
                    handleFileSend(); // Perform file transfer
                }
            }
        } catch (IOException e) {
            System.out.println("❌ Disconnected from server.");
        }
    }

    // Variables for file transfer
    private File fileToSend;                 // Reference to file being sent
    private FileInputStream fileInputStream; // Input stream to read file bytes

    /**
     * Initiates the process of sending a file:
     * - Prompts user to enter a file path
     * - Collects metadata (name, size, timestamp)
     * - Sends metadata as JSON to the server
     * @param nickname Nickname of the sender
     */
    private void sendFile(String nickname) {
        try {
            System.out.print("📂 Enter full file path to send: ");
            String path = scanner.nextLine();

            fileToSend = new File(path); // Load file from disk
            if (!fileToSend.exists() || !fileToSend.isFile()) {
                System.out.println("❌ File not found or invalid.");
                return;
            }

            // Create JSON metadata for the file
            JSONObject json = new JSONObject();
            json.put("sender", nickname);
            json.put("recipient", "server"); // Server will handle file distribution
            json.put("file_transfer", true); // Flag to indicate this is a file transfer
            json.put("file_name", fileToSend.getName());
            json.put("file_size", fileToSend.length());
            json.put("timestamp", String.valueOf(System.currentTimeMillis()));

            out.println(json.toString()); // Send metadata to server

        } catch (Exception e) {
            System.err.println("Error preparing file: " + e.getMessage());
        }
    }

    /**
     * Sends the file bytes to the server after receiving "READY_TO_RECEIVE".
     * Reads file in chunks and writes to the server output stream.
     */
    private void handleFileSend() {
        try {
            //r sending binary data (bytes) to socket
            //gives channel
            OutputStream os = socket.getOutputStream(); // Get socket output stream
            fileInputStream = new FileInputStream(fileToSend); // Read file contents
            byte[] buffer = new byte[4096]; // Buffer for file parts
            int bytesRead;

            // Read file and write to socket in chunks
            while ((bytesRead = fileInputStream.read(buffer)) != -1) {
                os.write(buffer, 0, bytesRead);
            }

            os.flush(); // Ensure all bytes are sent
            System.out.println("✅ File sent: " + fileToSend.getName());

        } catch (IOException e) {
            System.err.println("File send error: " + e.getMessage());

        } finally {
            // Close file input stream
            try {
                if (fileInputStream != null) fileInputStream.close();
            } catch (IOException ignored) {}
        }
    }

    /**
     * A simple trust manager that trusts all SSL certificates (⚠️ insecure).
     * For demonstration or testing only — not suitable for production use!
     */
    private static class SimpleTrustManager implements javax.net.ssl.X509TrustManager {
        public void checkClientTrusted(java.security.cert.X509Certificate[] certs, String authType) {}
        public void checkServerTrusted(java.security.cert.X509Certificate[] certs, String authType) {}
        public java.security.cert.X509Certificate[] getAcceptedIssuers() { return null; }
    }

    /**
     * Entry point of the client application.
     * Creates and starts the client.
     */
    public static void main(String[] args) {
        SSLClient client = new SSLClient();
        client.start(); // Begin interaction with server
    }
}
