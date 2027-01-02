package works.momens.server.support.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import works.momens.server.support.persistence.CheckConstraintEnumLinks;

/** 스냅샷의 enum 스키마가 {@code docs/spec/openapi.md}의 「값 집합이 정해진 필드」 절을 따르는지 검증합니다. */
class OpenApiEnumSchemaTest {

  private static final String DRAFT_STATUS_REASON =
      "DraftStatus는 저장하지 않고 계산하는 상태라 CHECK 제약이 없으며, generating과 ready를 받았을 때 클라이언트가 할 일을 값마다 설명합니다";

  private static final String SLUG_UNAVAILABLE_REASON =
      "slug를 사용할 수 없는 사유는 저장하지 않고 조회할 때 판정하는 값이라 CHECK 제약이 없습니다";

  /** CHECK 제약과 연결된 저장 값 집합과 다른 enum을 갖는 속성입니다. 키는 스냅샷의 JSON 경로이고 값은 사유입니다. */
  private static final Map<String, String> UNLINKED_ENUM_EXCEPTIONS =
      Map.of(
          "/components/schemas/TaskDetailResponse/properties/draft_status", DRAFT_STATUS_REASON,
          "/components/schemas/Task/properties/draft_status", DRAFT_STATUS_REASON,
          "/components/schemas/WorkspaceSlugAvailabilityResponse/properties/reason",
              SLUG_UNAVAILABLE_REASON);

  /** 설명에 enum 값을 두 개 이상 적는 속성입니다. 키는 스냅샷의 JSON 경로이고 값은 사유입니다. */
  private static final Map<String, String> DESCRIPTION_EXCEPTIONS =
      Map.of(
          "/components/schemas/TaskDetailResponse/properties/draft_status", DRAFT_STATUS_REASON,
          "/components/schemas/Task/properties/draft_status", DRAFT_STATUS_REASON);

  /** const를 선언한 속성과 그 값을 저장하는 컬럼입니다. 키는 스냅샷의 JSON 경로입니다. */
  private static final Map<String, StoredColumn> CONST_COLUMNS =
      Map.of(
          "/components/schemas/ConvertToTaskSignal/properties/action",
          new StoredColumn("signal_actions", "action_type"),
          "/components/schemas/DismissSignal/properties/action",
          new StoredColumn("signal_actions", "action_type"),
          "/components/schemas/ReviewSignal/properties/action",
          new StoredColumn("signal_actions", "action_type"));

  private static List<EnumProperty> properties;

  @BeforeAll
  static void collectEnumProperties() throws IOException {
    properties = new ArrayList<>();
    collect(OpenApiSnapshot.document(), "", properties);
  }

  @Test
  @DisplayName("null을 허용하는 속성에는 null을 포함하지 않는 enum을 선언하지 않는다")
  void nullablePropertyHasNoEnumWithoutNull() {
    assertThat(properties.stream().filter(EnumProperty::rejectsAllowedNull).map(EnumProperty::path))
        .as("OpenAPI 3.1에서는 enum이 null을 포함하지 않으면 null이 스키마 위반입니다")
        .isEmpty();
  }

  @Test
  @DisplayName("요청·응답 본문의 enum 값 집합은 CHECK 제약과 연결된 저장 값 집합 중 하나와 같다")
  void bodyEnumMatchesStoredValues() {
    Set<Set<String>> storedValueSets = CheckConstraintEnumLinks.storedValueSets();

    assertThat(
            properties.stream()
                .filter(property -> property.path().startsWith("/components/schemas/"))
                .filter(property -> !storedValueSets.contains(property.values()))
                .map(EnumProperty::path))
        .as(
            "enum이 CheckConstraintEnumLinks에 연결되어 있고 스키마에 저장 값이 생성되는지 확인하세요. 저장 값이 아닌 값 집합이면 사유와 함께 예외로 등록합니다")
        .containsExactlyInAnyOrderElementsOf(UNLINKED_ENUM_EXCEPTIONS.keySet());
  }

  @Test
  @DisplayName("enum을 선언한 속성의 설명은 enum 값을 두 개 이상 나열하지 않는다")
  void descriptionDoesNotListEnumValues() {
    assertThat(
            properties.stream()
                .filter(EnumProperty::listsValuesInDescription)
                .map(EnumProperty::path))
        .as("허용 값은 스키마의 enum에서 생성하므로 설명에 다시 적지 않습니다. 값마다 의미를 설명해야 하면 사유와 함께 예외로 등록합니다")
        .containsExactlyInAnyOrderElementsOf(DESCRIPTION_EXCEPTIONS.keySet());
  }

  @Test
  @DisplayName("const를 선언한 속성의 값은 그 속성을 저장하는 컬럼의 저장 값 중 하나이다")
  void constIsStoredValueOfColumn() throws IOException {
    Map<String, String> constValues = new LinkedHashMap<>();
    collectConst(
        OpenApiSnapshot.document().path("components").path("schemas"),
        "/components/schemas",
        constValues);

    assertThat(constValues.keySet())
        .as("const를 선언한 속성은 그 값을 저장하는 컬럼과 함께 CONST_COLUMNS에 등록합니다")
        .containsExactlyInAnyOrderElementsOf(CONST_COLUMNS.keySet());
    assertThat(constValues)
        .allSatisfy((path, value) -> {
          StoredColumn column = CONST_COLUMNS.get(path);
          assertThat(CheckConstraintEnumLinks.storedValuesOf(column.table(), column.column()))
              .as(path)
              .contains(value);
        });
  }

  private static void collectConst(JsonNode node, String path, Map<String, String> found) {
    if (node.isObject()) {
      if (node.path("const").isString()) {
        found.put(path, node.path("const").asString());
      }
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        collectConst(entry.getValue(), path + "/" + entry.getKey(), found);
      }
    } else if (node.isArray()) {
      for (int i = 0; i < node.size(); i++) {
        collectConst(node.get(i), path + "/" + i, found);
      }
    }
  }

  /** enum을 선언한 속성을 모읍니다. 목록 속성은 {@code items}의 enum을 속성 자신의 값으로 봅니다. */
  private static void collect(JsonNode node, String path, List<EnumProperty> found) {
    if (node.isObject()) {
      boolean itemsEnum = node.path("items").path("enum").isArray();
      JsonNode enumNode = itemsEnum ? node.path("items").path("enum") : node.path("enum");
      if (enumNode.isArray()) {
        found.add(EnumProperty.of(path, node, enumNode));
      }
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        if (!(itemsEnum && entry.getKey().equals("items"))) {
          collect(entry.getValue(), path + "/" + entry.getKey(), found);
        }
      }
    } else if (node.isArray()) {
      for (int i = 0; i < node.size(); i++) {
        collect(node.get(i), path + "/" + i, found);
      }
    }
  }

  private record StoredColumn(String table, String column) {}

  private record EnumProperty(
      String path, Set<String> values, boolean nullable, boolean enumHasNull, String description) {

    static EnumProperty of(String path, JsonNode property, JsonNode enumNode) {
      Set<String> values = new LinkedHashSet<>();
      boolean enumHasNull = false;
      for (JsonNode value : enumNode) {
        if (value.isNull()) {
          enumHasNull = true;
        } else {
          values.add(value.asString());
        }
      }
      JsonNode schema =
          property.path("items").path("enum").isArray() ? property.path("items") : property;
      boolean nullable = false;
      for (JsonNode type : schema.path("type")) {
        nullable |= "null".equals(type.asString());
      }
      return new EnumProperty(
          path, values, nullable, enumHasNull, property.path("description").asString(""));
    }

    boolean rejectsAllowedNull() {
      return nullable && !enumHasNull;
    }

    boolean listsValuesInDescription() {
      return values.stream().filter(this::mentions).count() >= 2;
    }

    private boolean mentions(String value) {
      return Pattern.compile(
              "(?<![A-Za-z0-9_:-])" + Pattern.quote(value) + "(?![A-Za-z0-9_-]|:\\S)")
          .matcher(description)
          .find();
    }
  }
}
