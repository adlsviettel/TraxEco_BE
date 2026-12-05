package com.trax.eco.factoryapi.service;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.trax.eco.factoryapi.model.TechSpecModels.AddressView;
import com.trax.eco.factoryapi.model.TechSpecModels.LineItemView;
import com.trax.eco.factoryapi.model.TechSpecModels.PartView;
import com.trax.eco.factoryapi.model.TechSpecModels.RosterView;
import com.trax.eco.factoryapi.model.TechSpecModels.TechSpecPage;
import com.trax.eco.factoryapi.model.TechSpecModels.TechSpecView;

/**
 * Chuẩn hoá response của /tech-specs.
 * Chấp nhận CẢ HAI dạng đang lệch nhau trong swagger (schema vs example)
 * và ghi lại cảnh báo để biết API thật đang trả theo dạng nào.
 */
@Component
public class TechSpecNormalizer {

	public TechSpecPage normalizePage(JsonNode root, Integer limit, Integer offset) {
		List<TechSpecView> items = new ArrayList<>();
		JsonNode arr = root.path("_embedded").path("techSpecs");
		if (!arr.isArray()) {
			// phòng trường hợp API trả thẳng mảng hoặc field khác tên
			if (root.isArray()) arr = root;
			else if (root.path("techSpecs").isArray()) arr = root.path("techSpecs");
			else if (root.path("items").isArray()) arr = root.path("items");
		}
		if (arr.isArray()) {
			for (JsonNode n : arr) items.add(normalize(n));
		}
		int total = root.path("totalCount").isNumber() ? root.path("totalCount").asInt() : items.size();
		JsonNode links = root.has("_links") ? root.get("_links") : null;
		return new TechSpecPage(total, limit, offset, items, links);
	}

	public TechSpecView normalize(JsonNode n) {
		Set<String> warn = new LinkedHashSet<>();

		String orderType = text(n, "orderType");
		if (orderType != null) {
			String canonical = canonicalOrderType(orderType);
			if (!canonical.equals(orderType)) {
				warn.add("orderType '" + orderType + "' không đúng enum (Regular/Test/Reorder) — đã chuẩn hoá");
			}
			orderType = canonical;
		}

		for (String req : List.of("destination", "retailerName", "customerName", "techDocCreatedAt")) {
			if (!n.hasNonNull(req)) warn.add("Thiếu trường bắt buộc '" + req + "'");
		}
		if (!n.has("shippingAddress")) warn.add("Thiếu trường bắt buộc 'shippingAddress'");

		return new TechSpecView(
				text(n, "poNumber"),
				text(n, "referencePONumber"),
				text(n, "recipeId"),
				text(n, "customerOrderNumber"),
				text(n, "techDocNumber"),
				text(n, "techDocCreatedAt"),
				text(n, "customerPO"),
				orderType,
				text(n, "workingNumber"),
				text(n, "articleNumber"),
				integer(n, "totalQuantity"),
				text(n, "orderDate"),
				text(n, "factoryCode"),
				text(n, "priorityType"),
				text(n, "leagueRule"),
				text(n, "destination"),
				text(n, "retailerName"),
				text(n, "customerName"),
				address(n.get("shippingAddress")),
				images(n.get("images"), warn),
				lineItems(n.get("lineItems"), warn),
				parts(n.get("parts"), warn),
				List.copyOf(warn),
				n);
	}

	// ---------------------------------------------------------------- images

	/** Schema: mảng Image[]; Example: object {Front, Back, ...}. Trả về map view -> url. */
	private Map<String, String> images(JsonNode node, Set<String> warn) {
		Map<String, String> out = new LinkedHashMap<>();
		if (node == null || node.isNull()) return out;
		if (node.isObject()) {
			warn.add("images trả về dạng object (schema khai báo là mảng)");
			putImages(node, out);
		} else if (node.isArray()) {
			for (JsonNode el : node) {
				if (el.isObject()) {
					putImages(el, out);
				} else if (el.isTextual()) {
					out.put("Image " + (out.size() + 1), el.asText());
				}
			}
		}
		return out;
	}

	private void putImages(JsonNode obj, Map<String, String> out) {
		Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
		while (it.hasNext()) {
			Map.Entry<String, JsonNode> e = it.next();
			if (e.getValue().isTextual()) out.put(e.getKey(), e.getValue().asText());
		}
	}

	// ------------------------------------------------------------ line items

	/** Schema: size = {label, sourcing}; Example: size = null, label/sourcing nằm ngoài. */
	private List<LineItemView> lineItems(JsonNode node, Set<String> warn) {
		List<LineItemView> out = new ArrayList<>();
		if (node == null || !node.isArray()) return out;
		for (JsonNode li : node) {
			String label = null;
			String sourcing = null;
			JsonNode size = li.get("size");
			if (size != null && size.isObject()) {
				label = text(size, "label");
				sourcing = text(size, "sourcing");
			} else if (size != null && size.isValueNode() && !size.isNull()) {
				label = size.asText();
			}
			if (label == null && li.hasNonNull("label")) {
				label = text(li, "label");
				warn.add("lineItems: label/sourcing nằm ngoài 'size' (schema yêu cầu size = {label, sourcing})");
			}
			if (sourcing == null && li.hasNonNull("sourcing")) {
				sourcing = text(li, "sourcing");
			}

			List<RosterView> rosters = new ArrayList<>();
			JsonNode rs = li.get("rosters");
			if (rs != null && rs.isArray()) {
				for (JsonNode r : rs) {
					rosters.add(new RosterView(
							text(r, "playerInitials"),
							text(r, "playerName"),
							text(r, "playerNumber"),
							integer(r, "quantity")));
				}
			}
			out.add(new LineItemView(integer(li, "quantity"), label, sourcing, rosters));
		}
		return out;
	}

	// ----------------------------------------------------------------- parts

	private List<PartView> parts(JsonNode node, Set<String> warn) {
		List<PartView> out = new ArrayList<>();
		if (node == null || !node.isArray()) return out;
		for (JsonNode p : node) {
			// size: string | {width, height}; ngoài ra còn height/width ở cấp ngoài
			String sizeText = null;
			String width = text(p, "width");
			String height = text(p, "height");
			JsonNode size = p.get("size");
			if (size != null && size.isObject()) {
				width = firstNonNull(text(size, "width"), width);
				height = firstNonNull(text(size, "height"), height);
			} else if (size != null && size.isValueNode() && !size.isNull()) {
				sizeText = size.asText();
			}

			// logoFile vs imageFile
			String logoFile = text(p, "logoFile");
			if (logoFile == null && p.hasNonNull("imageFile")) {
				logoFile = text(p, "imageFile");
				warn.add("parts: dùng 'imageFile' thay vì 'logoFile' như schema");
			}

			// logoColors vs logocolors
			List<String> logoColors = textList(p.get("logoColors"));
			if (logoColors.isEmpty() && p.has("logocolors")) {
				logoColors = textList(p.get("logocolors"));
				warn.add("parts: dùng 'logocolors' (viết thường) thay vì 'logoColors' như schema");
			}

			out.add(new PartView(
					text(p, "name"),
					textList(p.get("description")),
					text(p, "font"),
					sizeText,
					width,
					height,
					text(p, "location"),
					text(p, "application"),
					text(p, "text"),
					text(p, "style"),
					text(p, "type"),
					text(p, "colorIdentifier"),
					text(p, "colorDescription"),
					text(p, "textColorIdentifier"),
					text(p, "textColorDescription"),
					text(p, "strokeColorIdentifier"),
					text(p, "strokeColorDescription"),
					text(p, "variant"),
					logoFile,
					logoColors));
		}
		return out;
	}

	// --------------------------------------------------------------- helpers

	private AddressView address(JsonNode a) {
		if (a == null || !a.isObject()) return null;
		return new AddressView(
				text(a, "firstName"),
				text(a, "address1"),
				text(a, "address2"),
				text(a, "city"),
				text(a, "state"),
				text(a, "postalCode"),
				text(a, "country"),
				text(a, "telephone"));
	}

	static String canonicalOrderType(String v) {
		String s = v.trim().toLowerCase(Locale.ROOT);
		return switch (s) {
			case "regular" -> "Regular";
			case "test" -> "Test";
			case "reorder", "re-order" -> "Reorder";
			default -> v;
		};
	}

	/** Luôn trả String (giữ số 0 đầu của PO như 0901346766). */
	static String text(JsonNode n, String field) {
		if (n == null) return null;
		JsonNode v = n.get(field);
		if (v == null || v.isNull() || v.isMissingNode()) return null;
		if (v.isValueNode()) return v.asText();
		return v.toString();
	}

	static Integer integer(JsonNode n, String field) {
		JsonNode v = n == null ? null : n.get(field);
		if (v == null || v.isNull()) return null;
		if (v.isNumber()) return v.asInt();
		try {
			return Integer.valueOf(v.asText().trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	static List<String> textList(JsonNode v) {
		List<String> out = new ArrayList<>();
		if (v == null || v.isNull()) return out;
		if (v.isArray()) {
			for (JsonNode e : v) if (!e.isNull()) out.add(e.asText());
		} else if (v.isValueNode()) {
			out.add(v.asText());
		}
		return out;
	}

	private static String firstNonNull(String a, String b) {
		return a != null ? a : b;
	}
}
