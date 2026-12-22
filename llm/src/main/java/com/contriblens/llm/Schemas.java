package com.contriblens.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Map;

/** Dựng JSON schema trong phạm vi structured outputs hỗ trợ: mọi trường bắt buộc, không có trường lạ. */
final class Schemas {

    private Schemas() {
    }

    static ObjectNode string() {
        return node().put("type", "string");
    }

    static ObjectNode choice(String... values) {
        ObjectNode n = string();
        ArrayNode e = n.putArray("enum");
        for (String v : values) {
            e.add(v);
        }
        return n;
    }

    static ObjectNode array(JsonNode items) {
        ObjectNode n = node().put("type", "array");
        n.set("items", items);
        return n;
    }

    /** @param order thứ tự các trường, cũng là danh sách trường bắt buộc */
    static ObjectNode object(Map<String, JsonNode> fields, String... order) {
        ObjectNode n = node().put("type", "object");
        ObjectNode p = n.putObject("properties");
        ArrayNode required = n.putArray("required");
        for (String f : order) {
            p.set(f, fields.get(f));
            required.add(f);
        }
        return n.put("additionalProperties", false);
    }

    private static ObjectNode node() {
        return JsonNodeFactory.instance.objectNode();
    }
}
