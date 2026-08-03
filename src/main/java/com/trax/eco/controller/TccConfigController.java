package com.trax.eco.controller;

import com.trax.eco.entity.TccAppConfig;
import com.trax.eco.repository.TccAppConfigRepository;
import com.trax.eco.repository.TccRequestRepository;
import com.trax.eco.payload.response.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/tcc/config")
@CrossOrigin(origins = "*")
public class TccConfigController {

    @Autowired private TccAppConfigRepository configRepository;
    @Autowired private DataSource dataSource;
    @Autowired private TccRequestRepository requestRepository;

    @jakarta.annotation.PostConstruct
    public void initConfigTable() {
        String createTableSql = "IF NOT EXISTS (SELECT * FROM sys.objects WHERE object_id = OBJECT_ID(N'[dbo].[TCC_AppConfig]') AND type in (N'U')) " +
                "BEGIN " +
                "CREATE TABLE [dbo].[TCC_AppConfig] (" +
                "    [ConfigKey] VARCHAR(100) PRIMARY KEY," +
                "    [ConfigValue] NVARCHAR(MAX)," +
                "    [Description] NVARCHAR(255)," +
                "    [UpdatedBy] VARCHAR(50)," +
                "    [UpdatedAt] DATETIME DEFAULT GETDATE()" +
                ") " +
                "END";
                
        String seedDataSql = "IF NOT EXISTS (SELECT 1 FROM dbo.TCC_AppConfig WHERE ConfigKey = 'EMAIL_TEMPLATE_COMPLETED') " +
                "BEGIN " +
                "INSERT INTO dbo.TCC_AppConfig (ConfigKey, ConfigValue, Description) VALUES " +
                "('EMAIL_TEMPLATE_COMPLETED', '<p>Thông báo đến bạn Request <strong><RequestID></strong> đã được hoàn thành.</p>', 'Email template for Completed TCC Requests') " +
                "END";

        String seedOpsSql = """
                IF NOT EXISTS (SELECT 1 FROM dbo.TCC_AppConfig WHERE ConfigKey = 'OPERATION_CONFIG')
                BEGIN
                INSERT INTO dbo.TCC_AppConfig (ConfigKey, ConfigValue, Description) VALUES
                ('OPERATION_CONFIG', '[{"id": "op_1", "group": "Polo", "name": "1. Attach plastic + join inner /outer collar  /Cổ lá 2 có miếng nhựa", "difficulty": "Medium"}, {"id": "op_2", "group": "Polo", "name": "2. Attach collar stand to collar  /Cổ lá 3", "difficulty": "Medium"}, {"id": "op_3", "group": "Polo", "name": "3. Attach placket  / Trụ cổ", "difficulty": "Medium"}, {"id": "op_4", "group": "Polo", "name": "4.Trim flatknit collar  / Gọt cổ", "difficulty": "Easy"}, {"id": "op_5", "group": "Polo", "name": "5. Trim Flatknit insert front collar  / Gọt phối cổ", "difficulty": "Easy"}, {"id": "op_6", "group": "Polo", "name": "6. Attach halfmoon  / Đính bán nguyệt", "difficulty": "Complex"}, {"id": "op_7", "group": "Polo", "name": "7. Attack logo  /Đính - diễu logo", "difficulty": "Easy"}, {"id": "op_8", "group": "Polo", "name": "8. Others / New / Khác / Mới", "difficulty": "Medium"}, {"id": "op_9", "group": "Pants / Shorts / Skirt", "name": "1. Set pocket opening with zipper + welt +  lower bag + cut laser pocket opening  /Túi cơi dây kéo - Đính dây kéo + cơi + lót túi dưới + cắt laser", "difficulty": "Complex"}, {"id": "op_10", "group": "Pants / Shorts / Skirt", "name": "2. Set pocket opening with zipper +  lower bag + cut laser pocket opening  / Túi dây kéo - Dính dây kéo + lót túi dưới + cắt laser", "difficulty": "Complex"}, {"id": "op_11", "group": "Pants / Shorts / Skirt", "name": "3. set side pocket opening with zipper + upper bag / Túi xếp có dây kéo - Đính dây kéo + lót túi trên", "difficulty": "Complex"}, {"id": "op_12", "group": "Pants / Shorts / Skirt", "name": "4. Set side pocket with zipper +welt +  upper bag / Túi cơi dây kéo - Đính dây kéo + cơi + lót túi trên", "difficulty": "Medium"}, {"id": "op_13", "group": "Pants / Shorts / Skirt", "name": "5. Set side pocket self welt + upper bag / Túi xếp - Đính lót túi trên", "difficulty": "Easy"}, {"id": "op_14", "group": "Pants / Shorts / Skirt", "name": "6. Set pocket opening + upper & lower bag + cut laser pocket opening / Đính lót túi trên + dưới + cắt laser", "difficulty": "Medium"}, {"id": "op_15", "group": "Pants / Shorts / Skirt", "name": "7. Set back pocket with welt +zipper   lower bag + cut laser pocket opening / Túi sau có cơi - Đính cơi + dây kéo + lót túi dưới + cắt laser", "difficulty": "Medium"}, {"id": "op_16", "group": "Pants / Shorts / Skirt", "name": "8. Set back pocket with lower & upper bag + cut laser pocket opening / May túi sau - Đính lót túi trên + dưới + cắt laser", "difficulty": "Medium"}, {"id": "op_17", "group": "Pants / Shorts / Skirt", "name": "9. Set back pocket with zipper + lower bag + cut laser pocket opening  /May túi sau có dây kéo - Đính lót túi dưới + cắt laser", "difficulty": "Complex"}, {"id": "op_18", "group": "Pants / Shorts / Skirt", "name": "10. Sew dart  / May pen", "difficulty": "Easy"}, {"id": "op_19", "group": "Pants / Shorts / Skirt", "name": "11. Attach fold topstitch lower facing pocket bag  / Đính đáp túi + lược", "difficulty": "Easy"}, {"id": "op_20", "group": "Pants / Shorts / Skirt", "name": "12. Attach Patch pocket  /Túi đắp - Đính túi đắp", "difficulty": "Complex"}, {"id": "op_21", "group": "Pants / Shorts / Skirt", "name": "13. attach concealled zipper /Tra dây kéo", "difficulty": "Medium"}, {"id": "op_22", "group": "Pants / Shorts / Skirt", "name": "14. J design / Diễu J", "difficulty": "Medium"}, {"id": "op_23", "group": "Pants / Shorts / Skirt", "name": "15. Attach logo / Đính - diễu logo", "difficulty": "Easy"}, {"id": "op_24", "group": "Pants / Shorts / Skirt", "name": "16. Join Flaps  / Ráp nắp", "difficulty": "Easy"}, {"id": "op_25", "group": "Pants / Shorts / Skirt", "name": "17. Attach leg zipper  / Đính dây kéo ống", "difficulty": "Medium"}, {"id": "op_26", "group": "Pants / Shorts / Skirt", "name": "18. Others / New / Khác / Mới", "difficulty": "Medium"}, {"id": "op_27", "group": "Jacket / Vest", "name": "1. Set pocket opening with zipper + welt +  lower bag + cut laser pocket opening  / Túi cơi dây kéo - Đính dây kéo + cơi + lót túi dưới + cắt laser", "difficulty": "Complex"}, {"id": "op_28", "group": "Jacket / Vest", "name": "2. Set pocket opening + upper & lower bag + cut laser pocket opening  / Túi xếp - Đính lót túi trên + dưới + cắt laser", "difficulty": "Complex"}, {"id": "op_29", "group": "Jacket / Vest", "name": "3. set side pocket opening with zipper + upper bag / Túi xếp có dây kéo - Đính dây kéo + lót túi trên", "difficulty": "Medium"}, {"id": "op_30", "group": "Jacket / Vest", "name": "4. Set side pocket with zipper +welt +  upper bag / Túi cơi dây kéo - Đính dây kéo + cơi + lót túi trên", "difficulty": "Medium"}, {"id": "op_31", "group": "Jacket / Vest", "name": "5. Set pocket opening + upper bag +cut laser pocket opening  /Túi xếp - Đính lót túi trên + cắt laser", "difficulty": "Medium"}, {"id": "op_32", "group": "Jacket / Vest", "name": "6.Set side pocket Self welt + upper bag / Túi xếp - Đính lót túi trên", "difficulty": "Easy"}, {"id": "op_33", "group": "Jacket / Vest", "name": "7. Sew dart /May pen", "difficulty": "Easy"}, {"id": "op_34", "group": "Jacket / Vest", "name": "8. Attach fold topstitch lower facing pocket bag  /Đính - diễu đáp túi vào lót túi dưới", "difficulty": "Medium"}, {"id": "op_35", "group": "Jacket / Vest", "name": "9. Attach Patch pocket /Túi đắp - Đính túi đắp", "difficulty": "Complex"}, {"id": "op_36", "group": "Jacket / Vest", "name": "10. attach logo / Đính - diễu logo", "difficulty": "Medium"}, {"id": "op_37", "group": "Jacket / Vest", "name": "11. Join inner & outer collar  / Cổ lá 2 - Ráp cổ trong + ngoài", "difficulty": "Medium"}, {"id": "op_38", "group": "Jacket / Vest", "name": "12. Attach Front Zipper + stormflaps or garage  / Tra dây kéo thân trước + che dây kéo", "difficulty": "Complex"}, {"id": "op_39", "group": "Jacket / Vest", "name": "13. Trim collar Flatknit / Gọt cổ phụ liệu", "difficulty": "Easy"}, {"id": "op_40", "group": "Jacket / Vest", "name": "14. Attach placket  / Đính trụ", "difficulty": "Medium"}, {"id": "op_41", "group": "Jacket / Vest", "name": "15. attach halfmoon  / Đính bán nguyệt", "difficulty": "Complex"}, {"id": "op_42", "group": "Jacket / Vest", "name": "16, Attach half zipper  / Tra dây kéo 1/4", "difficulty": "Medium"}, {"id": "op_43", "group": "Jacket / Vest", "name": "17. Attach storm flap To zipper  / Đính che dây kéo vào dây kéo", "difficulty": "Medium"}, {"id": "op_44", "group": "Jacket / Vest", "name": "18. Join inner& outer collar stand  / Ráp chân cổ trong + ngoài", "difficulty": "Medium"}, {"id": "op_45", "group": "Jacket / Vest", "name": "19. Others / New /Khác / Mới", "difficulty": "Medium"}, {"id": "op_46", "group": "Dress / Sleeveless", "name": "1. Set pocket opening with zipper + welt +  lower bag + cut laser pocket opening  / Túi cơi dây kéo - Đính dây kéo + cơi + lót túi dưới + cắt laser", "difficulty": "Complex"}, {"id": "op_47", "group": "Dress / Sleeveless", "name": "2. Set pocket opening + upper & lower bag + cut laser pocket opening  /Túi xếp - Đính lót túi trên + dưới + cắt laser", "difficulty": "Complex"}, {"id": "op_48", "group": "Dress / Sleeveless", "name": "3. set side pocket opening with zipper + upper bag + cut laser pocket opening  /Túi sườn dây kéo - Đính dây kéo + lót túi trên + cắt laser", "difficulty": "Medium"}, {"id": "op_49", "group": "Dress / Sleeveless", "name": "4. Set pocket opening + upper bag + cut laser pocket opening  /Túi xếp - Đính lót túi trên + cắt laser", "difficulty": "Medium"}, {"id": "op_50", "group": "Dress / Sleeveless", "name": "5. Set back pocket with lower & upper bag + cut laser pocket opening / May túi sau - Đính lót túi trên + dưới + cắt laser", "difficulty": "Medium"}, {"id": "op_51", "group": "Dress / Sleeveless", "name": "6. Set back pocket with zipper + lower bag + cut laser pocket opening   /May túi sau có dây kéo - Đính lót túi dưới + cắt laser", "difficulty": "Medium"}, {"id": "op_52", "group": "Dress / Sleeveless", "name": "7. Sew dart  / May pen", "difficulty": "Easy"}, {"id": "op_53", "group": "Dress / Sleeveless", "name": "8. Attach fold T/S lower facing pocket bag /  Đính - diễu đáp túi vào lót túi dưới", "difficulty": "Medium"}, {"id": "op_54", "group": "Dress / Sleeveless", "name": "9. Attach Patch pocket / Túi đắp - Đính túi đắp", "difficulty": "Complex"}, {"id": "op_55", "group": "Dress / Sleeveless", "name": "10. Attach logo / Đính - diễu logo", "difficulty": "Medium"}, {"id": "op_56", "group": "Dress / Sleeveless", "name": "11. Attach halfmoon  /Đính bán nguyệt", "difficulty": "Complex"}, {"id": "op_57", "group": "Dress / Sleeveless", "name": "12. Attach half front zipper + garage  /Đính dây kéo 1/4", "difficulty": "Complex"}, {"id": "op_58", "group": "Dress / Sleeveless", "name": "13. Trim flatknit /Gọt cổ phụ liệu", "difficulty": "Easy"}, {"id": "op_59", "group": "Dress / Sleeveless", "name": "14. Attach placket /  Đính trụ", "difficulty": "Medium"}, {"id": "op_60", "group": "Dress / Sleeveless", "name": "15. join inner &outer collar   /Ráp cổ trong + ngoài", "difficulty": "Medium"}, {"id": "op_61", "group": "Dress / Sleeveless", "name": "16. Others / New  Khác / Mới", "difficulty": "Medium"}, {"id": "op_62", "group": "Tshirt / Long/short sleeve", "name": "1. Trim flatknit collar  / Gọt cổ phụ liệu", "difficulty": "Easy"}, {"id": "op_63", "group": "Tshirt / Long/short sleeve", "name": "2. Attach logo  / Đính - diễu logo", "difficulty": "Easy"}, {"id": "op_64", "group": "Tshirt / Long/short sleeve", "name": "3. attach placket  / Đính trụ", "difficulty": "Medium"}, {"id": "op_65", "group": "Tshirt / Long/short sleeve", "name": "4. Attach collar to front panel / Lược cổ vào thân", "difficulty": "Easy"}, {"id": "op_66", "group": "Tshirt / Long/short sleeve", "name": "5. attach patch pocket  /Túi đắp - Đính túi đắp", "difficulty": "Complex"}, {"id": "op_67", "group": "Tshirt / Long/short sleeve", "name": "6. join inner outer collar  /Ráp cổ trong + ngoài", "difficulty": "Medium"}, {"id": "op_68", "group": "Tshirt / Long/short sleeve", "name": "7. Others / New / Khác / Mới", "difficulty": "Medium"}]', 'Master List of Garment Operations and Difficulty Levels')
                END
                """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps1 = conn.prepareStatement(createTableSql);
             PreparedStatement ps2 = conn.prepareStatement(seedDataSql);
             PreparedStatement ps3 = conn.prepareStatement(seedOpsSql))
        {
            ps1.executeUpdate();
            ps2.executeUpdate();
            ps3.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    @GetMapping("/{key}")
    public ResponseEntity<ApiResponse<TccAppConfig>> getConfig(@PathVariable("key") String key) {
        Optional<TccAppConfig> config = configRepository.findById(key);
        return config.map(tccAppConfig -> ResponseEntity.ok(ApiResponse.success(tccAppConfig)))
                .orElseGet(() -> ResponseEntity.ok(ApiResponse.success(null)));
    }

    @PutMapping("/{key}")
    public ResponseEntity<ApiResponse<TccAppConfig>> updateConfig(
            @PathVariable("key") String key,
            @RequestBody Map<String, String> payload,
            @RequestHeader(value = "X-Username", required = false, defaultValue = "System") String username) {
        
        String value = payload.get("configValue");
        
        TccAppConfig config = configRepository.findById(key).orElseGet(() -> {
            TccAppConfig newConfig = new TccAppConfig();
            newConfig.setConfigKey(key);
            return newConfig;
        });
        
        config.setConfigValue(value);
        config.setUpdatedBy(username);
        
        TccAppConfig saved = configRepository.save(config);
        return ResponseEntity.ok(ApiResponse.success(saved));
    }
}
