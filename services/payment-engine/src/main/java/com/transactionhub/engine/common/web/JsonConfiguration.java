package com.transactionhub.engine.common.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.module.SimpleModule;

@Configuration(proxyBeanMethods = false)
class JsonConfiguration {

    /**
     * Rejects invisible control characters in text as soon as it arrives. They make names look identical when they
     * are not, and PostgreSQL cannot store NUL at all. Tabs and line breaks are allowed.
     */
    @Bean
    JacksonModule rejectControlCharacters() {
        return new SimpleModule("reject-control-characters").addDeserializer(String.class, new PlainText());
    }

    static final class PlainText extends StringDeserializer {

        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            String value = super.deserialize(parser, context);
            if (value != null && value.chars().anyMatch(PlainText::isForbidden)) {
                throw InvalidFormatException.from(parser, "Text must not contain control characters", value, String.class);
            }
            return value;
        }

        private static boolean isForbidden(int c) {
            return Character.isISOControl(c) && c != '\t' && c != '\n' && c != '\r';
        }
    }
}
