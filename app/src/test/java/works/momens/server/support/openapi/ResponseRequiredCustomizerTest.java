package works.momens.server.support.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverterContextImpl;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springdoc.core.customizers.JavaNullablePropertyCustomizer;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.providers.ObjectMapperProvider;

class ResponseRequiredCustomizerTest {

  @Test
  @DisplayName("@JsonInclude가 없는 응답 property는 nullable이어도 모두 required이고 null 타입을 유지한다")
  void requiresEveryPropertyWithoutJsonInclude() {
    OpenAPI openApi = customize(ResponseRequiredFixtures.PlainResponse.class, null);

    Schema<?> schema = schema(openApi, "PlainResponse");
    assertThat(schema.getRequired()).containsExactlyInAnyOrder("id", "memo_text");
    assertThat(property(schema, "memo_text").getTypes())
        .containsExactlyInAnyOrder("string", "null");
  }

  @Test
  @DisplayName("NON_NULL이면 nullable property만 optional이 되고 null 타입이 빠진다")
  void omitsOnlyNullablePropertiesWithNonNull() {
    OpenAPI openApi = customize(ResponseRequiredFixtures.NonNullResponse.class, null);

    Schema<?> schema = schema(openApi, "NonNullResponse");
    assertThat(schema.getRequired()).containsExactlyInAnyOrder("id", "version");
    assertThat(property(schema, "memo").getTypes()).containsExactly("string");
  }

  @Test
  @DisplayName("NON_EMPTY인 컬렉션 property는 optional이다")
  void omitsCollectionPropertiesWithNonEmpty() {
    OpenAPI openApi = customize(ResponseRequiredFixtures.NonEmptyResponse.class, null);

    Schema<?> schema = schema(openApi, "NonEmptyResponse");
    assertThat(schema.getRequired()).containsExactly("id");
  }

  @Test
  @DisplayName("응답이 참조하는 중첩 스키마에도 required를 선언한다")
  void appliesToNestedResponseSchemas() {
    OpenAPI openApi = customize(ResponseRequiredFixtures.NestingResponse.class, null);

    assertThat(schema(openApi, "NestingResponse").getRequired()).containsExactly("child");
    assertThat(schema(openApi, "NonNullResponse").getRequired())
        .containsExactlyInAnyOrder("id", "version");
  }

  @Test
  @DisplayName("요청 스키마의 required는 검증 애너테이션 기준 그대로 둔다")
  void keepsRequestSchemaRequired() {
    OpenAPI openApi =
        customize(
            ResponseRequiredFixtures.PlainResponse.class,
            ResponseRequiredFixtures.SampleRequest.class);

    Schema<?> schema = schema(openApi, "SampleRequest");
    assertThat(schema.getRequired()).containsExactly("name");
    assertThat(property(schema, "memo").getTypes()).containsExactlyInAnyOrder("string", "null");
  }

  @Test
  @DisplayName("요청과 응답이 같은 스키마를 쓰면 실패한다")
  void rejectsSchemaSharedByRequestAndResponse() {
    assertThatThrownBy(() ->
            customize(
                ResponseRequiredFixtures.PlainResponse.class,
                ResponseRequiredFixtures.PlainResponse.class))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("PlainResponse");
  }

  @Test
  @DisplayName("생략 조건을 판단할 수 없는 @JsonInclude 값이면 customizer에서 실패한다")
  void rejectsUnsupportedInclusion() {
    assertThatThrownBy(() -> customize(ResponseRequiredFixtures.NonDefaultResponse.class, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("NonDefaultResponse.ids");
  }

  @Test
  @DisplayName("NON_NULL인 nullable 객체 참조는 optional인 참조로 남고 문서가 직렬화된다")
  void keepsNullableReferenceAsOptionalReference() throws Exception {
    OpenAPI openApi = customize(ResponseRequiredFixtures.NullableRefResponse.class, null);

    assertNullableReferenceOmitted(openApi, "NullableRefResponse");
  }

  @Test
  @DisplayName("NON_NULL인 @Nullable 객체 참조는 oneOf를 접어 optional인 참조로 남는다")
  void foldsNullableReferenceOneOf() throws Exception {
    OpenAPI openApi = customize(ResponseRequiredFixtures.JspecifyNullableRefResponse.class, null);

    assertNullableReferenceOmitted(openApi, "JspecifyNullableRefResponse");
  }

  private static void assertNullableReferenceOmitted(OpenAPI openApi, String schemaName)
      throws Exception {
    Schema<?> schema = schema(openApi, schemaName);
    Schema<?> child = property(schema, "child");
    assertThat(schema.getRequired()).containsExactly("id");
    assertThat(child.get$ref()).isEqualTo(Components.COMPONENTS_SCHEMAS_REF + "Child");
    assertThat(child.getTypes()).isNull();
    assertThat(child.getOneOf()).isNull();
    assertThat(Json31.mapper().writeValueAsString(openApi)).contains(schemaName);
  }

  private static OpenAPI customize(Class<?> responseType, Class<?> requestType) {
    ResponseRequiredModelResolver resolver =
        new ResponseRequiredModelResolver(
            Json.mapper().copy().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE));
    // 앱처럼 @Nullable을 oneOf: [참조, null]로 바꾸는 springdoc converter를 resolver 앞에 둔다.
    ModelConverterContextImpl context =
        new ModelConverterContextImpl(
            List.of(
                new JavaNullablePropertyCustomizer(
                    new ObjectMapperProvider(new SpringDocConfigProperties())),
                resolver));
    Operation operation =
        new Operation()
            .responses(
                new ApiResponses()
                    .addApiResponse(
                        "200", new ApiResponse().content(content(context, responseType))));
    if (requestType != null) {
      operation.requestBody(new RequestBody().content(content(context, requestType)));
    }
    OpenAPI openApi =
        new OpenAPI()
            .paths(new Paths().addPathItem("/api/example", new PathItem().post(operation)))
            .components(new Components().schemas(Map.copyOf(context.getDefinedModels())));

    new ResponseRequiredCustomizer().customise(openApi);
    return openApi;
  }

  private static Content content(ModelConverterContextImpl context, Class<?> type) {
    context.resolve(new AnnotatedType(type).resolveAsRef(true));
    return new Content()
        .addMediaType(
            "application/json",
            new MediaType()
                .schema(
                    new Schema<>().$ref(Components.COMPONENTS_SCHEMAS_REF + type.getSimpleName())));
  }

  private static Schema<?> schema(OpenAPI openApi, String name) {
    return openApi.getComponents().getSchemas().get(name);
  }

  private static Schema<?> property(Schema<?> schema, String name) {
    return (Schema<?>) schema.getProperties().get(name);
  }
}
