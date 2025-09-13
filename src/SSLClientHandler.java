// Import SSL socket for secure client-server communication
import javax.net.ssl.SSLSocket;

// Input/output classes for reading/writing data
import java.io.*;

// Library for handling JSON objects (used for structured messages)
import org.json.JSONObject;

// File and path utilities to manage file storage
import java.nio.file.*;

// Date and time formatting for timestamping file names
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * This class handles all communication with a single client connected to the SSL chat server.
 * Each client runs on its own thread, handled by this Runnable implementation.
 */
public class SSLClientHandler implements Runnable {
    private SSLSocket socket;              // SSL socket connection to the client
    private BufferedReader in;             // Reads text input from the client
    private PrintWriter out;               // Sends text output to the client
    public String nickname;                // Client's unique nickname for identification in chat

    // Constants for file transfer
    private static final int BUFFER_SIZE = 4096;                    // Buffer size in bytes for file transfer
    private static final String FILE_STORAGE_DIR = "received_files"; // Directory to store incoming files

    /**
     * Constructor: Sets up I/O streams and ensures the file storage directory exists.
     * @param socket The SSL socket associated with a client connection
     */
    public SSLClientHandler(SSLSocket socket) {
        this.socket = socket;
        try {
            // Set up buffered reader and writer for text communication
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);

            // Create directory for storing files, if it doesn't already exist
            Files.createDirectories(Paths.get(FILE_STORAGE_DIR));
        } catch (IOException e) {
            System.err.println("Error initializing client handler streams: " + e.getMessage());
        }
    }

    /**
     * The main method for this thread: continuously listens for client messages,
     * processes commands or forwards messages to other clients.
     */
    @Override
    public void run() {
        try {
            // Ask the client to choose a unique nickname
            requestUniqueNickname();

            // Notify all users that a new user has joined the chat
            SSLServer.broadcast("🔔 " + nickname + " has joined the chat.", this);

            String msg;
            while ((msg = in.readLine()) != null) { // Continuously listen for client input
                if (msg.equalsIgnoreCase("/list")) { // Handle list command
                    sendUserList();
                    continue;
                }

                try {
                    // Try parsing message as JSON (used for both text and file messages)
                    JSONObject json = new JSONObject(msg);

                    // If it's a file transfer message
                    if (json.has("file_transfer") && json.getBoolean("file_transfer")) {
                        handleFileTransfer(json);  // Handle file upload from client
                        continue;
                    }

                    // It's a standard message: extract content and recipient
                    String content = json.getString("content");
                    String recipient = json.getString("recipient");
                    json.put("sender", nickname);  // Add sender info for traceability

                    System.out.println(json.toString()); // Log for debugging

                    // Broadcast to everyone or send privately
                    if (recipient.equalsIgnoreCase("all")) {
                        SSLServer.broadcast(nickname + ": " + content, this); // Public message
                    } else {
                        sendPrivateMessage(recipient, nickname + " (private): " + content); // Private message
                    }

                } catch (Exception e) {
                    out.println("⚠️ Invalid message format."); // Error if message is not valid JSON
                }
            }
        } catch (IOException e) {
            System.out.println("🔌 " + nickname + " disconnected."); // Connection closed
        } finally {
            // When client disconnects: cleanup and inform others
            SSLServer.clientHandlers.remove(this);
            SSLServer.broadcast("❌ " + nickname + " has left the chat.", this);
            try {
                socket.close();
            } catch (IOException e) {
                System.out.println("Error closing socket for " + nickname);
            }
        }
    }

    /**
     * Prompts the client for a nickname and ensures it’s not already in use.
     * Repeats until a valid, unique nickname is entered.
     */
    private void requestUniqueNickname() throws IOException {
        while (true) {
            out.println("👤 Enter your nickname:");
            String requestedNick = in.readLine();

            if (requestedNick == null || requestedNick.trim().isEmpty()) {
                out.println("❌ Nickname cannot be empty.");
                continue;
            }

            // Check that nickname is unique among all connected clients
            boolean taken = SSLServer.clientHandlers.stream()
                    .anyMatch(h -> h.nickname != null && h.nickname.equalsIgnoreCase(requestedNick));

            if (taken) {
                out.println("❗ Nickname already taken. Try another.");
            } else {
                this.nickname = requestedNick;
                out.println("✅ Welcome, " + nickname + "!");
                break;
            }
        }
    }

    /**
     * Sends a list of all connected users to this client.
     */
    private void sendUserList() {
        StringBuilder userList = new StringBuilder("👥 Online users:\n");
        for (SSLClientHandler handler : SSLServer.clientHandlers) {
            if (handler.nickname != null) {
                userList.append("• ").append(handler.nickname).append("\n");
            }
        }
        out.println(userList.toString());
    }

    /**
     * Sends a private message to a specific user.
     * If the recipient does not exist, sends an error message back.
     */
    private void sendPrivateMessage(String recipientNickname, String message) {
        boolean found = false;
        for (SSLClientHandler handler : SSLServer.clientHandlers) {
            if (handler.nickname != null && handler.nickname.equalsIgnoreCase(recipientNickname)) {
                handler.sendMessage(message);
                found = true;
                break;
            }
        }

        if (!found) {
            out.println("⚠️ User '" + recipientNickname + "' not found.");
        }
    }

    /**
     * Sends a text message to this client.
     * @param message The message to send
     */
    public void sendMessage(String message) {
        out.println(message);
    }

    /**
     * Handles receiving a file from the client.
     * It saves the file using the sender’s nickname and a timestamp to avoid overwriting files.
     */
    private void handleFileTransfer(JSONObject json) {
        try {
            String fileName = json.getString("file_name");     // Original file name
            long fileSize = json.getLong("file_size");         // File size in bytes

            // Get timestamp from JSON or use current time if missing
            String timestamp = json.optString("timestamp",
                    new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date()));

            // Notify the client that the server is ready to receive the file
            out.println("READY_TO_RECEIVE");

            // Prepare to receive raw file bytes from the socket
            InputStream is = socket.getInputStream();
            File file = new File(FILE_STORAGE_DIR, nickname + "_" + timestamp + "_" + fileName);

            // Write the incoming bytes to a file
            try (FileOutputStream fos = new FileOutputStream(file)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                long totalRead = 0;
                int read;

                // Keep reading until the whole file is received
                while (totalRead < fileSize &&
                        (read = is.read(buffer, 0, (int) Math.min(BUFFER_SIZE, fileSize - totalRead))) != -1) {
                    fos.write(buffer, 0, read);
                    totalRead += read;
                }
                fos.flush(); // Ensure all data is written to disk
            }

            // Confirm file was received successfully
            out.println("✅ File received: " + fileName + " (" + fileSize + " bytes)");
            SSLServer.broadcast("📁 " + nickname + " sent a file: " + fileName, this);

        } catch (Exception e) {
            // Handle any errors in file receiving
            out.println("❌ File transfer failed: " + e.getMessage());
            System.err.println("File transfer error: " + e.getMessage());
        }
    }
}
