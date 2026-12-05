package com.trax.eco.factoryapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.factoryapi.model.TechSpecModels.TechSpecView;

class TechSpecNormalizerTest {

	private final ObjectMapper mapper = new ObjectMapper();
	private final TechSpecNormalizer normalizer = new TechSpecNormalizer();

	@Test
	void handlesSwaggerExampleShape() throws Exception {
		// đúng dạng "example" trong swagger: images object, size null + label ngoài,
		// imageFile, logocolors, orderType viết thường, poNumber có số 0 đầu
		String json = """
				{
				  "poNumber": "0901346660", "recipeId": 87238188, "orderType": "regular", "totalQuantity": 5,
				  "images": { "Front": "f.png", "Back": "b.png" },
				  "lineItems": [ { "quantity": 2, "size": null, "label": "M 38-40", "sourcing": 40,
				                   "rosters": [ { "playerInitials": "JZ", "playerName": "Jose", "playerNumber": 1 } ] } ],
				  "parts": [ { "name": "crest", "imageFile": "x.ai", "logocolors": ["black"],
				               "size": { "height": "6.0 cm", "width": "6.0 cm" } },
				             { "name": "num", "size": "15.2 cm", "description": ["Part 30"] } ]
				}
				""";
		TechSpecView v = normalizer.normalize(mapper.readTree(json));

		assertThat(v.poNumber()).isEqualTo("0901346660");
		assertThat(v.recipeId()).isEqualTo("87238188");
		assertThat(v.orderType()).isEqualTo("Regular");
		assertThat(v.images()).containsEntry("Front", "f.png").hasSize(2);
		assertThat(v.lineItems().get(0).sizeLabel()).isEqualTo("M 38-40");
		assertThat(v.lineItems().get(0).sizeSourcing()).isEqualTo("40");
		assertThat(v.lineItems().get(0).rosters().get(0).playerNumber()).isEqualTo("1");
		assertThat(v.parts().get(0).logoFile()).isEqualTo("x.ai");
		assertThat(v.parts().get(0).logoColors()).containsExactly("black");
		assertThat(v.parts().get(0).width()).isEqualTo("6.0 cm");
		assertThat(v.parts().get(1).sizeText()).isEqualTo("15.2 cm");
		assertThat(v.specWarnings()).isNotEmpty();
	}

	@Test
	void handlesSwaggerSchemaShape() throws Exception {
		// đúng dạng "schema": images mảng, size object, logoFile, logoColors
		String json = """
				{
				  "poNumber": "0132563981", "orderType": "Reorder",
				  "destination": "US", "retailerName": "R", "customerName": "C", "techDocCreatedAt": "2025-01-01",
				  "shippingAddress": { "city": "Woodbridge" },
				  "images": [ { "Front": "f.png" }, { "Hero": "h.png" } ],
				  "lineItems": [ { "quantity": 1, "size": { "label": "S 34-36", "sourcing": "36" } } ],
				  "parts": [ { "name": "logo", "logoFile": "y.ai", "logoColors": ["white"], "height": "5 cm", "width": "4 cm" } ]
				}
				""";
		TechSpecView v = normalizer.normalize(mapper.readTree(json));

		assertThat(v.images()).containsKeys("Front", "Hero");
		assertThat(v.lineItems().get(0).sizeLabel()).isEqualTo("S 34-36");
		assertThat(v.parts().get(0).logoFile()).isEqualTo("y.ai");
		assertThat(v.parts().get(0).height()).isEqualTo("5 cm");
		assertThat(v.shippingAddress().city()).isEqualTo("Woodbridge");
		assertThat(v.specWarnings()).isEmpty();
	}
}
