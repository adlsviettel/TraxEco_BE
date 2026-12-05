package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class InswFileService {

    private static final Logger logger = LoggerFactory.getLogger(InswFileService.class);

    @Autowired
    private DataSource dataSource;

    @Value("${app.file-storage-path:D:\\insw-files}")
    private String fileStoragePath;

    // ─── List files with latest push status ────────────────────────────────────
    public List<Map<String, Object>> listFiles() {
        String sql = """
            SELECT f.FileId, f.FileName, f.FileSize, f.StoragePath, f.ImportedBy, f.ImportedAt,
                   f.ParseStatus, f.ParseError, f.TotalItems, f.IsDeleted,
                   p.Status AS PushStatus, p.PushedAt,
                   f.FileHash, f.FileType
            FROM dbo.INSW_ImportedFiles f WITH (NOLOCK)
            OUTER APPLY (
                SELECT TOP 1 Status, PushedAt
                FROM dbo.INSW_PushLog
                WHERE FileId = f.FileId
                ORDER BY PushedAt DESC
            ) p
            WHERE f.IsDeleted = 0
            ORDER BY f.ImportedAt DESC
            """;
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("fileId", rs.getInt("FileId"));
                row.put("fileName", rs.getString("FileName"));
                row.put("fileSize", rs.getLong("FileSize"));
                row.put("storagePath", rs.getString("StoragePath"));
                row.put("importedBy", rs.getString("ImportedBy"));
                row.put("importedAt", rs.getString("ImportedAt"));
                row.put("parseStatus", rs.getString("ParseStatus"));
                row.put("parseError", rs.getString("ParseError"));
                row.put("totalItems", rs.getInt("TotalItems"));
                row.put("isDeleted", rs.getBoolean("IsDeleted"));
                row.put("latestPushStatus", rs.getString("PushStatus"));
                row.put("latestPushDate", rs.getString("PushedAt"));
                row.put("fileType", rs.getString("FileType"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error listing files: {}", e.getMessage());
        }
        return result;
    }

    // ─── Get file detail with header + items ────────────────────────────────────
    public Map<String, Object> getFileDetail(int fileId) {
        Map<String, Object> result = new LinkedHashMap<>();
        try (Connection conn = dataSource.getConnection()) {
            // File info
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT * FROM dbo.INSW_ImportedFiles WITH (NOLOCK) WHERE FileId = ?")) {
                stmt.setInt(1, fileId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) return null;
                    result.put("fileId", rs.getInt("FileId"));
                    result.put("fileName", rs.getString("FileName"));
                    result.put("fileSize", rs.getLong("FileSize"));
                    result.put("importedBy", rs.getString("ImportedBy"));
                    result.put("importedAt", rs.getString("ImportedAt"));
                    result.put("parseStatus", rs.getString("ParseStatus"));
                    result.put("totalItems", rs.getInt("TotalItems"));
                }
            }
            // Header
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT * FROM dbo.INSW_DocumentHeaders WITH (NOLOCK) WHERE FileId = ?")) {
                stmt.setInt(1, fileId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        Map<String, Object> header = new LinkedHashMap<>();
                        header.put("nomorPengajuan", rs.getString("NomorPengajuan"));
                        header.put("tanggalPengajuan", rs.getString("TanggalPengajuan"));
                        header.put("nomorPendaftaran", rs.getString("NomorPendaftaran"));
                        header.put("tanggalPendaftaran", rs.getString("TanggalPendaftaran"));
                        result.put("header", header);
                    } else {
                        result.put("header", null);
                    }
                }
            }
            // Items
            List<Map<String, Object>> items = new ArrayList<>();
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT * FROM dbo.INSW_DocumentItems WITH (NOLOCK) WHERE FileId = ? ORDER BY ItemNo")) {
                stmt.setInt(1, fileId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("itemNo", rs.getInt("ItemNo"));
                        item.put("kodeHS", rs.getString("KodeHS"));
                        item.put("uraianBarang", rs.getString("UraianBarang"));
                        item.put("kodeBarang", rs.getString("KodeBarang"));
                        item.put("jumlah", rs.getString("Jumlah"));
                        item.put("satuan", rs.getString("Satuan"));
                        item.put("harga", rs.getString("Harga"));
                        item.put("amount", rs.getString("Amount"));
                        item.put("nilaiPabean", rs.getString("NilaiPabean"));
                        item.put("negara", rs.getString("Negara"));
                        item.put("kategoriBarang", rs.getString("KategoriBarang"));
                        item.put("kondisiBarang", rs.getString("KondisiBarang"));
                        items.add(item);
                    }
                }
            }
            result.put("items", items);
            // Latest push
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT TOP 1 Status, PushedAt FROM dbo.INSW_PushLog WHERE FileId = ? ORDER BY PushedAt DESC")) {
                stmt.setInt(1, fileId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        result.put("latestPushStatus", rs.getString("Status"));
                        result.put("latestPushDate", rs.getString("PushedAt"));
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error getting file detail for id={}: {}", fileId, e.getMessage());
            return null;
        }
        return result;
    }

    // ─── Upload file ────────────────────────────────────────────────────────────
    public Map<String, Object> uploadFile(String fileName, byte[] fileBytes, String username, String fileType) {
        try (Connection conn = dataSource.getConnection()) {
            // BE chạy ở đâu thì lưu file tại máy đó theo cấu hình application.properties (mặc định C:/TraxEcoData)
            String storagePath = fileStoragePath;
            String subfolderFormat = "yyyy" + File.separator + "MM";

            // Check duplicate filename
            try (PreparedStatement chk = conn.prepareStatement(
                    "SELECT COUNT(*) FROM dbo.INSW_ImportedFiles WHERE FileName = ? AND IsDeleted = 0")) {
                chk.setString(1, fileName);
                try (ResultSet rs = chk.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        return Map.of("error", "File '" + fileName + "' already exists");
                    }
                }
            }

            // Build path
            String subfolder = LocalDateTime.now().format(DateTimeFormatter.ofPattern(subfolderFormat));
            Path dir = Paths.get(storagePath, subfolder);
            Files.createDirectories(dir);
            Path filePath = dir.resolve(fileName);
            Files.write(filePath, fileBytes);

            // Compute hash
            String hash = computeSha256(fileBytes);

            // Insert record
            String sql = "INSERT INTO dbo.INSW_ImportedFiles (FileName, FileSize, StoragePath, FileHash, ImportedBy, ParseStatus, FileType) " +
                    "VALUES (?, ?, ?, ?, ?, 'pending', ?); SELECT SCOPE_IDENTITY();";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, fileName);
                stmt.setLong(2, fileBytes.length);
                stmt.setString(3, filePath.toString());
                stmt.setString(4, hash);
                stmt.setString(5, username);
                stmt.setString(6, fileType);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        int fileId = rs.getInt(1);
                        // Audit
                        insertAuditLog(conn, username, "import", "file", fileId, "Uploaded: " + fileName);
                        // Return
                        Map<String, Object> result = new LinkedHashMap<>();
                        result.put("fileId", fileId);
                        result.put("fileName", fileName);
                        result.put("fileSize", fileBytes.length);
                        result.put("storagePath", filePath.toString());
                        result.put("importedBy", username);
                        result.put("parseStatus", "pending");
                        result.put("totalItems", 0);
                        result.put("isDeleted", false);
                        return result;
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Error uploading file: {}", e.getMessage());
            return Map.of("error", e.getMessage());
        }
        return Map.of("error", "Unknown error");
    }

    // ─── Save parsed data (header + items) ──────────────────────────────────────
    public boolean saveParsedData(int fileId, Map<String, Object> header, List<Map<String, Object>> items, String username) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Delete old data
                try (PreparedStatement del = conn.prepareStatement("DELETE FROM dbo.INSW_DocumentItems WHERE FileId = ?")) {
                    del.setInt(1, fileId);
                    del.execute();
                }
                try (PreparedStatement del = conn.prepareStatement("DELETE FROM dbo.INSW_DocumentHeaders WHERE FileId = ?")) {
                    del.setInt(1, fileId);
                    del.execute();
                }
                // Insert header
                if (header != null) {
                    try (PreparedStatement stmt = conn.prepareStatement(
                            "INSERT INTO dbo.INSW_DocumentHeaders (FileId, NomorPengajuan, TanggalPengajuan, NomorPendaftaran, TanggalPendaftaran) VALUES (?,?,?,?,?)")) {
                        stmt.setInt(1, fileId);
                        stmt.setString(2, (String) header.get("nomorPengajuan"));
                        stmt.setString(3, (String) header.get("tanggalPengajuan"));
                        stmt.setString(4, (String) header.get("nomorPendaftaran"));
                        stmt.setString(5, (String) header.get("tanggalPendaftaran"));
                        stmt.execute();
                    }
                }
                // Insert items
                String itemSql = "INSERT INTO dbo.INSW_DocumentItems (FileId, ItemNo, KodeHS, UraianBarang, KodeBarang, Jumlah, Satuan, Harga, Amount, NilaiPabean, Negara, KategoriBarang, KondisiBarang) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
                try (PreparedStatement stmt = conn.prepareStatement(itemSql)) {
                    for (Map<String, Object> item : items) {
                        stmt.setInt(1, fileId);
                        stmt.setInt(2, toInt(item.get("itemNo")));
                        stmt.setString(3, str(item.get("kodeHS")));
                        stmt.setString(4, str(item.get("uraianBarang")));
                        stmt.setString(5, str(item.get("kodeBarang")));
                        stmt.setString(6, toDecimalStr(item.get("jumlah")));
                        stmt.setString(7, str(item.get("satuan")));
                        stmt.setString(8, toDecimalStr(item.get("harga")));
                        stmt.setString(9, toDecimalStr(item.get("amount")));
                        stmt.setString(10, toDecimalStr(item.get("nilaiPabean")));
                        stmt.setString(11, str(item.get("negara")));
                        stmt.setString(12, str(item.get("kategoriBarang")));
                        stmt.setString(13, str(item.get("kondisiBarang")));
                        stmt.addBatch();
                    }
                    stmt.executeBatch();
                }
                // Update file status
                try (PreparedStatement stmt = conn.prepareStatement(
                        "UPDATE dbo.INSW_ImportedFiles SET ParseStatus = 'success', TotalItems = ?, ParsedAt = GETDATE() WHERE FileId = ?")) {
                    stmt.setInt(1, items.size());
                    stmt.setInt(2, fileId);
                    stmt.execute();
                }
                conn.commit();
                insertAuditLog(conn, username, "parse", "file", fileId,
                        "Parsed " + items.size() + " items" + (header != null && header.get("nomorPengajuan") != null ? " (Dok: " + header.get("nomorPengajuan") + ")" : ""));
                return true;
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        } catch (Exception e) {
            logger.error("Error saving parsed data for fileId={}: {}", fileId, e.getMessage());
            return false;
        }
    }

    // ─── Soft delete ────────────────────────────────────────────────────────────
    public boolean deleteFile(int fileId, String username) {
        try (Connection conn = dataSource.getConnection()) {
            String fileName = null;
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT FileName FROM dbo.INSW_ImportedFiles WITH (NOLOCK) WHERE FileId = ?")) {
                stmt.setInt(1, fileId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        fileName = rs.getString("FileName");
                    }
                }
            } catch (SQLException ignored) {}

            try (PreparedStatement stmt = conn.prepareStatement(
                    "UPDATE dbo.INSW_ImportedFiles SET IsDeleted = 1 WHERE FileId = ?")) {
                stmt.setInt(1, fileId);
                int rows = stmt.executeUpdate();
                if (rows > 0) {
                    String detail = fileName != null ? "Deleted file: " + fileName : "Deleted file (ID: " + fileId + ")";
                    insertAuditLog(conn, username, "delete", "file", fileId, detail);
                    return true;
                }
            }
        } catch (SQLException e) {
            logger.error("Error deleting file id={}: {}", fileId, e.getMessage());
        }
        return false;
    }

    // ─── Get file for direct view / download ────────────────────────────────────
    public Map<String, Object> getFileForView(int fileId) {
        String sql = "SELECT FileName, StoragePath FROM dbo.INSW_ImportedFiles WITH (NOLOCK) WHERE FileId = ? AND IsDeleted = 0";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, fileId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String fileName = rs.getString("FileName");
                    String storagePath = rs.getString("StoragePath");

                    // 1. Direct path check from INSW_ImportedFiles record
                    if (storagePath != null && !storagePath.isEmpty()) {
                        File file = new File(storagePath);
                        if (file.exists() && file.isFile()) {
                            return Map.of("fileName", fileName, "file", file);
                        }
                    }

                    // 2. Configured network storage path from INSW_AppConfig (e.g. \\192.168.1.248\Tu\tsi)
                    String configStoragePath = getAppConfig(conn, "file_storage_path", null);
                    if (configStoragePath != null && !configStoragePath.isBlank()) {
                        File fallback = findFileInDirectory(new File(configStoragePath), fileName);
                        if (fallback != null && fallback.exists() && fallback.isFile()) {
                            return Map.of("fileName", fileName, "file", fallback);
                        }
                    }

                    // 3. Configured local storage path from application.properties (e.g. C:\TraxEcoData)
                    if (fileStoragePath != null && !fileStoragePath.isBlank()) {
                        File fallback = findFileInDirectory(new File(fileStoragePath), fileName);
                        if (fallback != null && fallback.exists() && fallback.isFile()) {
                            return Map.of("fileName", fileName, "file", fallback);
                        }
                    }

                    logger.warn("PDF file not found in storage. fileId={}, fileName={}, recordedPath={}", fileId, fileName, storagePath);
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding file for view fileId={}: {}", fileId, e.getMessage());
        }
        return null;
    }

    private File findFileInDirectory(File dir, String targetName) {
        return findFileInDirectory(dir, targetName, 0, 4);
    }

    private File findFileInDirectory(File dir, String targetName, int currentDepth, int maxDepth) {
        if (dir == null || !dir.exists() || targetName == null || currentDepth > maxDepth) return null;
        File direct = new File(dir, targetName);
        if (direct.exists() && direct.isFile()) return direct;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    File found = findFileInDirectory(f, targetName, currentDepth + 1, maxDepth);
                    if (found != null) return found;
                } else if (f.getName().equalsIgnoreCase(targetName)) {
                    return f;
                }
            }
        }
        return null;
    }

    // ─── Helpers ────────────────────────────────────────────────────────────────
    private String getAppConfig(Connection conn, String key, String defaultVal) throws SQLException {
        // Case-insensitive query to support SQL Server case-sensitive collations (e.g., file_storage_path vs FILE_STORAGE_PATH)
        try (PreparedStatement stmt = conn.prepareStatement(
                "SELECT ConfigValue FROM dbo.INSW_ApiConfig WHERE LOWER(ConfigKey) = LOWER(?)")) {
            stmt.setString(1, key);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next() && rs.getString(1) != null && !rs.getString(1).isEmpty()) return rs.getString(1);
            }
        } catch (SQLException ignored) {}
        try (PreparedStatement stmt = conn.prepareStatement(
                "SELECT ConfigValue FROM dbo.INSW_AppConfig WHERE LOWER(ConfigKey) = LOWER(?)")) {
            stmt.setString(1, key);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getString(1) : defaultVal;
            }
        }
    }

    void insertAuditLog(Connection conn, String username, String action, String entityType, int entityId, String detail) {
        try (PreparedStatement stmt = conn.prepareStatement(
                "INSERT INTO dbo.INSW_AuditLog (Username, Action, EntityType, EntityId, Detail) VALUES (?,?,?,?,?)")) {
            stmt.setString(1, username);
            stmt.setString(2, action);
            stmt.setString(3, entityType);
            stmt.setInt(4, entityId);
            stmt.setString(5, detail);
            stmt.execute();
        } catch (SQLException e) {
            logger.warn("Failed to write audit log: {}", e.getMessage());
        }
    }

    private String computeSha256(byte[] data) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String str(Object o) { return o == null ? null : o.toString(); }
    private int toInt(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(o.toString()); } catch (Exception e) { return 0; }
    }
    private String toDecimalStr(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        if (s.isEmpty()) return null;
        
        // Remove everything except numbers, dots, commas, dashes
        s = s.replaceAll("[^0-9.,\\-]", "");
        
        // Handle Indonesian format like "1.000.000,50" -> "1000000.50"
        // If there's a comma and a dot, guess which is decimal separator
        int lastComma = s.lastIndexOf(',');
        int lastDot = s.lastIndexOf('.');
        if (lastComma > lastDot) {
            // "1.000,50" or "1000,50" -> comma is decimal
            s = s.replace(".", "");
            s = s.replace(",", ".");
        } else if (lastDot > lastComma) {
            // "1,000.50" -> dot is decimal
            s = s.replace(",", "");
        } else if (lastComma != -1) {
            // Only commas, e.g., "1,50", treat as decimal
            s = s.replace(",", ".");
        }
        
        if (s.isEmpty() || s.equals(".")) return null;
        return s;
    }
}
