package com.docintel.extraction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Builds the JSON schema the LLM must follow (OpenAI Structured Outputs, strict mode).
 *
 * <p>Every header field is an object {@code {value, confidence, evidence}}:
 * <ul>
 *   <li>{@code value}      – the extracted value or null (never guessed)</li>
 *   <li>{@code confidence} – 0..1, the model's own certainty</li>
 *   <li>{@code evidence}   – the exact text snippet the value was read from; we verify it really exists</li>
 * </ul>
 * Strict mode requires every property to be listed in "required" and {@code additionalProperties:false};
 * optional values are expressed with a nullable type, e.g. {@code ["string","null"]}.
 */
public final class InvoiceSchema {

    public static final String NAME = "invoice_extraction";

    private InvoiceSchema() {
    }

    public static ObjectNode build(ObjectMapper mapper) {
        ObjectNode root = object(mapper);
        ObjectNode props = (ObjectNode) root.get("properties");

        props.set("is_invoice", type(mapper, "boolean",
                "false when the text is not an invoice, bill or receipt (e.g. a terms & conditions page)"));
        props.set(Fields.INVOICE_NUMBER, field(mapper, "string", "Invoice / bill / receipt number exactly as printed"));
        props.set(Fields.INVOICE_DATE, field(mapper, "string", "Issue date in ISO format YYYY-MM-DD"));
        props.set(Fields.SUPPLIER_NAME, field(mapper, "string", "Seller / issuer of the invoice"));
        props.set(Fields.CUSTOMER_NAME, field(mapper, "string", "Buyer / bill-to party"));
        props.set(Fields.CURRENCY, field(mapper, "string", "ISO 4217 code such as USD, EUR, GBP, BDT"));
        props.set(Fields.SUBTOTAL, field(mapper, "number", "Amount before tax"));
        props.set(Fields.TAX, field(mapper, "number", "Total tax / VAT / GST amount"));
        props.set(Fields.TOTAL, field(mapper, "number", "Final amount payable"));

        ObjectNode item = object(mapper);
        ObjectNode itemProps = (ObjectNode) item.get("properties");
        itemProps.set("description", nullable(mapper, "string"));
        itemProps.set("quantity", nullable(mapper, "number"));
        itemProps.set("unit_price", nullable(mapper, "number"));
        itemProps.set("amount", nullable(mapper, "number"));
        requireAll(item);

        ObjectNode lineItems = mapper.createObjectNode();
        lineItems.put("type", "array");
        lineItems.put("description", "Billed rows only – never subtotal, tax or total rows");
        lineItems.set("items", item);
        props.set(Fields.LINE_ITEMS, lineItems);

        props.set("notes", nullable(mapper, "string"));
        requireAll(root);
        return root;
    }

    /** {value, confidence, evidence} wrapper used for every header field. */
    private static ObjectNode field(ObjectMapper mapper, String valueType, String description) {
        ObjectNode f = object(mapper);
        f.put("description", description);
        ObjectNode p = (ObjectNode) f.get("properties");
        p.set("value", nullable(mapper, valueType));
        p.set("confidence", type(mapper, "number", "0.0 to 1.0"));
        p.set("evidence", nullable(mapper, "string"));
        requireAll(f);
        return f;
    }

    private static ObjectNode object(ObjectMapper mapper) {
        ObjectNode o = mapper.createObjectNode();
        o.put("type", "object");
        o.putObject("properties");
        o.put("additionalProperties", false);
        return o;
    }

    private static ObjectNode nullable(ObjectMapper mapper, String type) {
        ObjectNode n = mapper.createObjectNode();
        ArrayNode types = n.putArray("type");
        types.add(type).add("null");
        return n;
    }

    private static ObjectNode type(ObjectMapper mapper, String type, String description) {
        ObjectNode n = mapper.createObjectNode();
        n.put("type", type);
        n.put("description", description);
        return n;
    }

    private static void requireAll(ObjectNode object) {
        ArrayNode required = object.putArray("required");
        object.get("properties").fieldNames().forEachRemaining(required::add);
    }
}
