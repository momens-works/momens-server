package works.momens.server.support.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import works.momens.server.support.persistence.CheckConstraintEnumLinks;

/**
 * 응답 문자열 필드의 enum 스키마 선언 규칙을 검증합니다. 규칙은 {@code docs/spec/openapi.md}의 「값 집합이 정해진 필드」 절을 따릅니다.
 *
 * <p>어떤 문자열 필드가 CHECK 제약이 있는 컬럼의 값을 반환하는지는 기계적으로 판정할 수 없으므로, enum을 선언해야 할 필드가 누락되었는지는 검증하지 않습니다.
 * 선언한 enum이 올바른지만 검증합니다.
 */
class OpenApiEnumSchemaTest {

  /** 값 목록을 {@code allowableValues}로 직접 적는 필드입니다. 키는 {@code 클래스의 전체 이름#필드 이름}이고 값은 사유입니다. */
  private static final Map<String, String> ALLOWABLE_VALUES_EXCEPTIONS =
      Map.of(
          "works.momens.server.mobile.board.dto.response.TaskDetailResponse#draftStatus",
          "DraftStatus의 상수 이름을 소문자로 변환한 값을 응답하며, DraftStatus에는 저장 값을 반환하는 @JsonValue가 없습니다",
          "works.momens.server.mobile.signal.dto.response.ConvertToTaskResponse$Task#draftStatus",
          "DraftStatus의 상수 이름을 소문자로 변환한 값을 응답하며, DraftStatus에는 저장 값을 반환하는 @JsonValue가 없습니다");

  /** 설명에 enum 값을 두 개 이상 적는 속성입니다. 키는 스냅샷의 JSON 경로이고 값은 사유입니다. 값마다 의미가 달라 설명이 필요한 경우에만 등록합니다. */
  private static final Map<String, String> DESCRIPTION_EXCEPTIONS =
      Map.of(
          "/components/schemas/TaskDetailResponse/properties/draft_status",
          "generating과 ready를 받았을 때 클라이언트가 할 일을 값마다 설명합니다",
          "/components/schemas/Task/properties/draft_status",
          "generating과 ready를 받았을 때 클라이언트가 할 일을 값마다 설명합니다");

  @Test
  @DisplayName("null을 허용하는 속성의 enum은 null을 포함한다")
  void nullableEnumIncludesNull() throws IOException {
    List<String> violations = new ArrayList<>();
    collectNullableEnumViolations(OpenApiSnapshot.document(), "", violations);

    assertThat(violations)
        .as("OpenAPI 3.1에서는 enum이 null을 포함하지 않으면 null이 스키마 위반입니다. null을 반환하는 필드에는 enum을 선언하지 않습니다")
        .isEmpty();
  }

  @Test
  @DisplayName("enum을 선언한 속성의 설명은 enum 값을 두 개 이상 나열하지 않는다")
  void enumDescriptionDoesNotListValues() throws IOException {
    List<String> violations = new ArrayList<>();
    collectDescriptionViolations(OpenApiSnapshot.document(), "", violations);

    assertThat(violations)
        .as("허용 값은 스키마의 enum에서 생성하므로 설명에 다시 적지 않습니다. 값마다 의미를 설명해야 하면 사유와 함께 예외로 등록합니다")
        .containsExactlyInAnyOrderElementsOf(DESCRIPTION_EXCEPTIONS.keySet());
  }

  @Test
  @DisplayName("필드가 참조한 enum의 스키마 값은 CHECK 제약과 연결된 저장 값과 같다")
  void referencedEnumMatchesStoredValues() throws IOException {
    JsonNode schemas = OpenApiSnapshot.document().path("components").path("schemas");
    Map<Class<?>, Set<String>> storedValues = CheckConstraintEnumLinks.storedValuesByEnum();
    List<String> violations = new ArrayList<>();
    int checked = 0;

    for (Class<?> type : mainRecords()) {
      for (RecordComponent component : type.getRecordComponents()) {
        Class<?> enumType = referencedEnum(field(type, component));
        if (enumType == null) {
          continue;
        }
        checked++;
        String location = type.getName() + "#" + component.getName();
        Set<String> expected = storedValues.get(enumType);
        if (expected == null) {
          violations.add(
              location
                  + ": "
                  + enumType.getSimpleName()
                  + "이 CheckConstraintEnumLinks에 연결되어 있지 않습니다");
          continue;
        }
        JsonNode property =
            schemas.path(schemaName(type)).path("properties").path(propertyName(type, component));
        if (property.isMissingNode()) {
          violations.add(location + ": 스냅샷에서 속성을 찾을 수 없습니다");
          continue;
        }
        Set<String> actual = enumValues(property.has("items") ? property.path("items") : property);
        if (!actual.equals(expected)) {
          violations.add(location + ": 스키마 " + actual + ", 저장 값 " + expected);
        }
      }
    }

    assertThat(checked).as("enum을 참조하는 필드를 찾지 못했습니다").isPositive();
    assertThat(violations)
        .as("참조한 enum이 CHECK 제약과 연결되어 있고 @JsonValue가 저장 값을 반환하는지 확인하세요")
        .isEmpty();
  }

  @Test
  @DisplayName("DTO 필드는 등록된 예외를 제외하고 allowableValues로 값 목록을 직접 적지 않는다")
  void allowableValuesAreNotWrittenByHand() {
    Set<String> found = new LinkedHashSet<>();
    for (Class<?> type : mainRecords()) {
      for (RecordComponent component : type.getRecordComponents()) {
        Field field = field(type, component);
        Schema schema = field.getAnnotation(Schema.class);
        ArraySchema arraySchema = field.getAnnotation(ArraySchema.class);
        if ((schema != null && schema.allowableValues().length > 0)
            || (arraySchema != null && arraySchema.schema().allowableValues().length > 0)) {
          found.add(type.getName() + "#" + component.getName());
        }
      }
    }

    assertThat(found)
        .as(
            "값 집합이 보장되는 필드는 @Schema(implementation = <도메인 enum>.class)로 enum을 생성합니다. 직접 적어야 하면 사유와 함께 예외로 등록합니다")
        .containsExactlyInAnyOrderElementsOf(ALLOWABLE_VALUES_EXCEPTIONS.keySet());
  }

  private static void collectNullableEnumViolations(
      JsonNode node, String path, List<String> violations) {
    if (node.isObject()) {
      JsonNode enumNode = node.path("enum");
      if (enumNode.isArray() && allowsNull(node.path("type")) && !containsNull(enumNode)) {
        violations.add(path);
      }
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        collectNullableEnumViolations(entry.getValue(), path + "/" + entry.getKey(), violations);
      }
    } else if (node.isArray()) {
      for (JsonNode element : node) {
        collectNullableEnumViolations(element, path, violations);
      }
    }
  }

  private static void collectDescriptionViolations(
      JsonNode node, String path, List<String> violations) {
    if (node.isObject()) {
      JsonNode values = node.has("items") ? node.path("items").path("enum") : node.path("enum");
      String description = node.path("description").asString("");
      if (values.isArray() && !description.isEmpty()) {
        List<String> mentioned = new ArrayList<>();
        for (JsonNode value : values) {
          if (value.isString() && mentions(description, value.asString())) {
            mentioned.add(value.asString());
          }
        }
        if (mentioned.size() >= 2) {
          violations.add(path);
        }
      }
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        collectDescriptionViolations(entry.getValue(), path + "/" + entry.getKey(), violations);
      }
    } else if (node.isArray()) {
      for (JsonNode element : node) {
        collectDescriptionViolations(element, path, violations);
      }
    }
  }

  private static boolean mentions(String description, String value) {
    return Pattern.compile("(?<![A-Za-z0-9_:-])" + Pattern.quote(value) + "(?![A-Za-z0-9_:-])")
        .matcher(description)
        .find();
  }

  private static boolean allowsNull(JsonNode type) {
    if (type.isArray()) {
      for (JsonNode element : type) {
        if ("null".equals(element.asString())) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean containsNull(JsonNode values) {
    for (JsonNode value : values) {
      if (value.isNull()) {
        return true;
      }
    }
    return false;
  }

  private static Set<String> enumValues(JsonNode schema) {
    Set<String> values = new LinkedHashSet<>();
    for (JsonNode value : schema.path("enum")) {
      values.add(value.asString());
    }
    return values;
  }

  private static List<Class<?>> mainRecords() {
    return MainSourceClasses.imported().stream()
        .<Class<?>>map(javaClass -> javaClass.reflect())
        .filter(Class::isRecord)
        .toList();
  }

  private static Field field(Class<?> type, RecordComponent component) {
    try {
      return type.getDeclaredField(component.getName());
    } catch (NoSuchFieldException e) {
      throw new IllegalStateException(type.getName() + "#" + component.getName(), e);
    }
  }

  /** 필드의 {@code @Schema} 또는 {@code @ArraySchema}의 항목 스키마가 참조하는 enum을 반환합니다. 없으면 {@code null}입니다. */
  private static Class<?> referencedEnum(Field field) {
    Schema schema = field.getAnnotation(Schema.class);
    if (schema != null && schema.implementation().isEnum()) {
      return schema.implementation();
    }
    ArraySchema arraySchema = field.getAnnotation(ArraySchema.class);
    if (arraySchema != null && arraySchema.schema().implementation().isEnum()) {
      return arraySchema.schema().implementation();
    }
    return null;
  }

  private static String schemaName(Class<?> type) {
    Schema schema = type.getAnnotation(Schema.class);
    return schema != null && !schema.name().isBlank() ? schema.name() : type.getSimpleName();
  }

  /** 스키마 property 이름을 반환합니다. {@code ModelResolver}의 snake_case 전략과 같은 규칙으로 변환합니다. */
  private static String propertyName(Class<?> type, RecordComponent component) {
    JsonProperty property = field(type, component).getAnnotation(JsonProperty.class);
    if (property != null && !property.value().isEmpty()) {
      return property.value();
    }
    return component.getName().replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT);
  }
}
