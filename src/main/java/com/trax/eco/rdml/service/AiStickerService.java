package com.trax.eco.rdml.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.rdml.dto.AiExtractResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class AiStickerService {

    @Value("${ai.gemini.api-key:}")
    private String apiKey;

    @Value("${ai.gemini.model:gemini-2.5-flash}")
    private String modelName;

    @Value("${ai.sticker.extractor:gemini}")
    private String extractor;

    @Value("${ai.modal.api-url:}")
    private String modalApiUrl;

    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    public AiExtractResult extractSticker(MultipartFile file, String itemType) {
        if ("modal".equalsIgnoreCase(extractor)) {
            try {
                byte[] processedImage = resizeImageIfNeeded(file);
                return callModalVision(processedImage, itemType);
            } catch (Exception e) {
                log.error("Error during Modal AI extraction", e);
                throw new RuntimeException("AI Extraction failed (Modal): " + e.getMessage(), e);
            }
        }

        log.info("extractSticker called. Configured API Key prefix: {}", 
            apiKey != null && apiKey.length() > 6 ? apiKey.substring(0, 6) : apiKey);

        // If API key is blank or placeholder, return high-quality mock data
        if (apiKey == null || apiKey.trim().isEmpty() || apiKey.contains("your-key") || apiKey.contains("API_KEY")) {
            log.info("Gemini API key is not configured or placeholder. Falling back to Mock Data for {}", itemType);
            return getMockData(itemType);
        }

        try {
            byte[] processedImage = resizeImageIfNeeded(file);
            String base64Image = Base64.getEncoder().encodeToString(processedImage);
            String mimeType = file.getContentType() != null ? file.getContentType() : "image/jpeg";

            return callGeminiVision(base64Image, mimeType, itemType);
        } catch (Exception e) {
            log.error("Error during AI extraction", e);
            throw new RuntimeException("AI Extraction failed: " + e.getMessage(), e);
        }
    }

    private byte[] resizeImageIfNeeded(MultipartFile file) throws IOException {
        BufferedImage originalImage = ImageIO.read(file.getInputStream());
        if (originalImage == null) {
            return file.getBytes();
        }

        int maxDimension = 800;
        int width = originalImage.getWidth();
        int height = originalImage.getHeight();

        if (width <= maxDimension && height <= maxDimension) {
            return file.getBytes();
        }

        double ratio = (double) width / height;
        int newWidth = width;
        int newHeight = height;

        if (width > height) {
            newWidth = maxDimension;
            newHeight = (int) (maxDimension / ratio);
        } else {
            newHeight = maxDimension;
            newWidth = (int) (maxDimension * ratio);
        }

        BufferedImage resizedImage = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = resizedImage.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(originalImage, 0, 0, newWidth, newHeight, null);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(resizedImage, "jpg", baos);
        return baos.toByteArray();
    }

    private AiExtractResult callGeminiVision(String base64Image, String mimeType, String itemType) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + modelName + ":generateContent?key=" + apiKey;

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        String prompt = getPromptForType(itemType);

        // Build Gemini 1.5 payload structure
        Map<String, Object> textPart = Map.of("text", prompt);
        Map<String, Object> inlineData = Map.of(
                "mimeType", mimeType,
                "data", base64Image
        );
        Map<String, Object> imagePart = Map.of("inlineData", inlineData);
        Map<String, Object> parts = Map.of("parts", List.of(textPart, imagePart));
        Map<String, Object> contents = Map.of("contents", List.of(parts));
        
        // Request JSON output
        Map<String, Object> responseMimeType = Map.of("responseMimeType", "application/json");
        Map<String, Object> payload = Map.of(
                "contents", List.of(parts),
                "generationConfig", responseMimeType
        );

        String jsonPayload = objectMapper.writeValueAsString(payload);
        HttpEntity<String> entity = new HttpEntity<>(jsonPayload, headers);

        ResponseEntity<String> response = restTemplate.postForEntity(url, entity, String.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new RuntimeException("Gemini API call failed with status: " + response.getStatusCode());
        }

        return parseGeminiResponse(response.getBody());
    }

    private String getPromptForType(String itemType) {
        if ("ACCESSORY".equalsIgnoreCase(itemType)) {
            return "You are an expert accessory sticker reader for the garment industry.\n" +
                    "Analyze the provided image of an accessory sticker and extract the following fields.\n" +
                    "Return ONLY a raw JSON object matching the schema below without any formatting, code blocks or markdown:\n" +
                    "{\n" +
                    "  \"itemCode\": \"The item code or article code\",\n" +
                    "  \"supplierName\": \"The supplier or manufacturer name\",\n" +
                    "  \"origin\": \"The country of origin (e.g. Vietnam, China, Taiwan)\",\n" +
                    "  \"composition\": \"Material composition (e.g. 100% Nylon, Brass, Polyester)\",\n" +
                    "  \"specification\": \"Technical specifications (e.g. #5 Coil, Metal Hook)\",\n" +
                    "  \"size\": \"Size if present (e.g. 20cm, 15mm)\",\n" +
                    "  \"colorName\": \"Color description or color code (e.g. Matte Black, Raw White)\",\n" +
                    "  \"description\": \"Any additional descriptive details (e.g. Vislon, metal, tape type)\",\n" +
                    "  \"remark\": \"Any other important notes\"\n" +
                    "}\n" +
                    "If a field cannot be found, set its value to null. Do not invent information.";
        } else {
            // Default to FABRIC
            return "You are an expert fabric sticker reader for the garment industry.\n" +
                    "Analyze the provided image of a fabric roll sticker and extract the following fields.\n" +
                    "Return ONLY a raw JSON object matching the schema below without any formatting, code blocks or markdown:\n" +
                    "{\n" +
                    "  \"itemCode\": \"The item code or article code (e.g. XPP-P1185-1)\",\n" +
                    "  \"supplierName\": \"The supplier or manufacturer name (e.g. Shinkong Textile)\",\n" +
                    "  \"origin\": \"The country of origin (e.g. Taiwan, Vietnam, China)\",\n" +
                    "  \"fabricName\": \"The name or brand of the fabric (e.g. SOLAR COOL-SHINE, Cordura)\",\n" +
                    "  \"composition\": \"Must be ONLY one of these values: 'Synthetic', 'Natural', or 'Natural blend'.\",\n" +
                    "  \"compositionDetail\": \"Detailed composition percentage (e.g. 100% Recycled Polyester, P(RECYCLED) 100%, 88% Nylon 12% Spandex)\",\n" +
                    "  \"function\": \"Fabric function features (e.g. Wicking, Stretch, Quick dry, Air permeable)\",\n" +
                    "  \"weightGsm\": \"Weight in GSM (only the numeric value as string, e.g., '62', '145')\",\n" +
                    "  \"cuttableWidth\": \"Cuttable width in inches or cm (only the numeric value as string, e.g., '58')\",\n" +
                    "  \"colorName\": \"Color name or color code (e.g. Navy Blue, White)\",\n" +
                    "  \"structure\": \"Fabric structure: Knit or Woven\",\n" +
                    "  \"description\": \"General description or construction details (e.g. 123 x 158, P40D SOLAR COOL-SHINE X P40D SOLAR COOL-SHINE)\",\n" +
                    "  \"remark\": \"Any other important notes\"\n" +
                    "}\n" +
                    "If a field cannot be found, set its value to null. Do not invent information.";
        }
    }

    private AiExtractResult parseGeminiResponse(String responseBody) throws Exception {
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode candidates = root.path("candidates");
        if (candidates.isArray() && candidates.size() > 0) {
            String text = candidates.get(0)
                    .path("content")
                    .path("parts")
                    .get(0)
                    .path("text")
                    .asText();

            // Clean markdown blocks if Gemini returned them despite request
            text = text.trim();
            if (text.startsWith("```json")) {
                text = text.substring(7);
            }
            if (text.startsWith("```")) {
                text = text.substring(3);
            }
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3);
            }
            text = text.trim();

            return objectMapper.readValue(text, AiExtractResult.class);
        }
        throw new RuntimeException("No candidates returned from Gemini API");
    }

    private AiExtractResult getMockData(String itemType) {
        if ("ACCESSORY".equalsIgnoreCase(itemType)) {
            return AiExtractResult.builder()
                    .itemCode("ACC-ZIP-MOCK88")
                    .supplierName("YKK Vietnam Co., Ltd")
                    .origin("Vietnam")
                    .composition("Zinc Alloy / Polyester")
                    .specification("Vislon Zipper #5 Open-End")
                    .size("65 cm")
                    .colorName("Matte Navy Blue")
                    .description("Vislon #5 zipper with metal slider")
                    .remark("Auto-extracted via local AI demo mode")
                    .build();
        } else {
            return AiExtractResult.builder()
                    .itemCode("FB-NY-8899-MOCK")
                    .supplierName("Formosa Taffeta Co., Ltd")
                    .origin("Taiwan")
                    .composition("Synthetic")
                    .compositionDetail("88% Nylon, 12% Spandex")
                    .fabricName("Taffeta Stretch")
                    .function("Stretch, Durable")
                    .weightGsm("135")
                    .cuttableWidth("58")
                    .colorName("Desert Sage Green")
                    .structure("Woven")
                    .description("70D Nylon x 40D Spandex plain woven")
                    .remark("Auto-extracted via local AI demo mode")
                    .build();
        }
    }

    private AiExtractResult callModalVision(byte[] imageBytes, String itemType) {
        log.info("Calling Modal serverless endpoint: {}", modalApiUrl);
        if (modalApiUrl == null || modalApiUrl.trim().isEmpty()) {
            throw new RuntimeException("Modal API URL (ai.modal.api-url) is not configured in application.properties");
        }

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);

            String url = modalApiUrl;
            if (!url.contains("?")) {
                url += "?itemType=" + itemType;
            } else {
                url += "&itemType=" + itemType;
            }

            HttpEntity<byte[]> entity = new HttpEntity<>(imageBytes, headers);
            ResponseEntity<String> response = restTemplate.postForEntity(url, entity, String.class);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                String responseBody = response.getBody();
                
                // Write debug file
                try {
                    java.io.File logDir = new java.io.File("logs");
                    if (!logDir.exists()) {
                        logDir.mkdirs();
                    }
                    java.nio.file.Files.write(
                        java.nio.file.Paths.get("logs/modal_raw_response.txt"), 
                        responseBody.getBytes(java.nio.charset.StandardCharsets.UTF_8)
                    );
                } catch (Exception ex) {
                    log.error("Failed writing debug log", ex);
                }
                
                log.info("Modal API raw response: {}", responseBody);
                JsonNode jsonNode = objectMapper.readTree(responseBody);
                if (jsonNode.has("error")) {
                    throw new RuntimeException(jsonNode.get("error").asText());
                }
                
                return objectMapper.readValue(responseBody, AiExtractResult.class);
            } else {
                throw new RuntimeException("Modal server returned status: " + response.getStatusCode());
            }
        } catch (Exception e) {
            log.error("Failed calling Modal API", e);
            throw new RuntimeException("Modal API error: " + e.getMessage(), e);
        }
    }
}
