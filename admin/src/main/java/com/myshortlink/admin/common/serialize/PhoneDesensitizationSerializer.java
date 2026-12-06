package com.myshortlink.admin.common.serialize;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class PhoneDesensitizationSerializer extends ValueSerializer<String> {

    @Override
    public void serialize(String phone, JsonGenerator generator, SerializationContext context) {
        if (phone == null) {
            generator.writeNull();
            return;
        }
        generator.writeString(desensitize(phone));
    }

    private String desensitize(String phone) {
        if (phone.length() >= 7) {
            int prefixLen = 3;
            int suffixLen = Math.min(4, phone.length() - prefixLen - 1);
            int maskLen = phone.length() - prefixLen - suffixLen;
            return phone.substring(0, prefixLen)
                    + "*".repeat(maskLen)
                    + phone.substring(phone.length() - suffixLen);
        }
        return phone;
    }
}
