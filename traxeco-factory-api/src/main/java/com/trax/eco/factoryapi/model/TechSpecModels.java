package com.trax.eco.factoryapi.model;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Dữ liệu đã được "chuẩn hoá" để UI dùng ổn định, bất kể API thật trả theo
 * schema hay theo ví dụ (swagger đang lệch nhau ở nhiều chỗ).
 */
public final class TechSpecModels {

	private TechSpecModels() {
	}

	public record TechSpecPage(
			int totalCount,
			Integer limit,
			Integer offset,
			List<TechSpecView> items,
			JsonNode links) {
	}

	public record TechSpecView(
			String poNumber,
			String referencePONumber,
			String recipeId,
			String customerOrderNumber,
			String techDocNumber,
			String techDocCreatedAt,
			String customerPO,
			String orderType,
			String workingNumber,
			String articleNumber,
			Integer totalQuantity,
			String orderDate,
			String factoryCode,
			String priorityType,
			String leagueRule,
			String destination,
			String retailerName,
			String customerName,
			AddressView shippingAddress,
			Map<String, String> images,
			List<LineItemView> lineItems,
			List<PartView> parts,
			/** Các điểm dữ liệu thật lệch so với schema swagger (để báo lại adidas). */
			List<String> specWarnings,
			/** JSON gốc nhận được từ API — để đối chiếu khi debug. */
			JsonNode raw) {

		public TechSpecView withImages(Map<String, String> updatedImages) {
			return new TechSpecView(poNumber, referencePONumber, recipeId, customerOrderNumber, techDocNumber,
					techDocCreatedAt, customerPO, orderType, workingNumber, articleNumber, totalQuantity, orderDate,
					factoryCode, priorityType, leagueRule, destination, retailerName, customerName, shippingAddress,
					updatedImages, lineItems, parts, specWarnings, raw);
		}
	}

	public record AddressView(
			String firstName,
			String address1,
			String address2,
			String city,
			String state,
			String postalCode,
			String country,
			String telephone) {
	}

	public record LineItemView(
			Integer quantity,
			String sizeLabel,
			String sizeSourcing,
			List<RosterView> rosters) {
	}

	public record RosterView(
			String playerInitials,
			String playerName,
			String playerNumber,
			Integer quantity) {
	}

	public record PartView(
			String name,
			List<String> description,
			String font,
			String sizeText,
			String width,
			String height,
			String location,
			String application,
			String text,
			String style,
			String type,
			String colorIdentifier,
			String colorDescription,
			String textColorIdentifier,
			String textColorDescription,
			String strokeColorIdentifier,
			String strokeColorDescription,
			String variant,
			String logoFile,
			List<String> logoColors) {
	}
}
