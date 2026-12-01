package com.temk.chatbot.tools;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.core.context.SecurityContextHolder;

import com.temk.chatbot.backend.BackendClientConfig;
import com.temk.chatbot.security.TurnToken;
import com.temk.chatbot.security.TurnTokenAuthentication;

/**
 * Contrato de las herramientas de MotionParts (Toby, fase 1) con WireMock: rutas, cabeceras, mapeo de
 * datos, stock como cache de MAIA, garaje y enlaces. No se llama a un backend real ni a un LLM.
 */
class MotionPartsToolsTest {

	private static final String SERVICE_KEY = "test-internal-key";

	private static final String TURN_TOKEN = "turn-token-motionparts";

	private static final String PRODUCTS_PATH = "/api/internal/v1/products";

	private static final String VEHICLES_PATH = "/api/internal/v1/vehicles";

	private static final String ME_CONTEXT_PATH = "/api/internal/v1/me/context";

	private static final String FRONTEND_BASE = "https://shop.test";

	private static final String PRODUCT_JSON = """
			{
			  "id": "665f1c2a9b1e4a0012ab34cd",
			  "reference": "TEST-MP-BRAKE-001",
			  "name": "Pastillas de freno delanteras TEST",
			  "description": "Juego de 4 pastillas para eje delantero.",
			  "price": 189900.0,
			  "currency": "COP",
			  "formattedPrice": "$ 189.900,00",
			  "stock": 7,
			  "stockStatus": "IN_STOCK",
			  "mainImage": "https://cdn.example.test/brake.jpg",
			  "gallery": ["https://cdn.example.test/brake-2.jpg"],
			  "model3dUrl": null,
			  "categoryIds": ["cat-frenos"],
			  "subcategoryIds": ["sub-pastillas"],
			  "compatibleVehicleKeys": ["toyota_corolla_2020", "toyota_corolla_1.8l"],
			  "active": true,
			  "featured": true
			}
			""";

	private static final String PRODUCTS_JSON = """
			{"items":[%s],
			 "page":{"number":0,"size":12,"totalItems":1,"totalPages":1,"hasNext":false}}
			""".formatted(PRODUCT_JSON);

	private static final String STOCK_JSON = """
			{"productId":"665f1c2a9b1e4a0012ab34cd","reference":"TEST-MP-BRAKE-001","stock":7,
			 "stockStatus":"IN_STOCK","source":"MAIA_CACHE","asOf":"2026-10-30T15:39:05-05:00"}
			""";

	private static final String COMPATIBILITY_JSON = """
			{"productId":"665f1c2a9b1e4a0012ab34cd",
			 "vehicleIds":["665f1c2a9b1e4a0012000001"],
			 "vehicleKeys":["toyota_corolla_2020","toyota_corolla_1.8l"],
			 "vehicles":[{"id":"665f1c2a9b1e4a0012000001","brand":"Toyota","model":"Corolla","year":2020,
			   "engine":"1.8L","fuel":"Hibrido","transmission":"Automatico","version":"SE","active":true}]}
			""";

	private static final String VEHICLES_JSON = """
			{"items":[{"id":"665f1c2a9b1e4a0012000001","brand":"Toyota","model":"Corolla","year":2020,
			   "engine":"1.8L","fuel":"Hibrido","transmission":"Automatico","version":"SE",
			   "compatibilityKeys":["toyota_corolla_2020","toyota_corolla_1.8l"],"active":true}],
			 "page":{"number":0,"size":12,"totalItems":1,"totalPages":1,"hasNext":false}}
			""";

	private static final String ME_CONTEXT_JSON = """
			{"identity":{"userId":"user-test-1","displayName":"Juan Perez","role":"CLIENTE"},
			 "consent":{"sensitiveData":false},
			 "vehicles":[
			   {"id":"v-1","brand":"Toyota","model":"Corolla","year":2020,"engine":"1.8L","fuel":"Hibrido",
			    "transmission":"Automatico","version":"SE","active":false},
			   {"id":"v-2","brand":"Toyota","model":"Hilux","year":2021,"engine":"2.8L","fuel":"Diesel",
			    "transmission":"Manual","version":"SRX","active":true}]}
			""";

	private static WireMockServer backend;

	@BeforeAll
	static void startBackend() {
		backend = new WireMockServer(WireMockConfiguration.options().dynamicPort());
		backend.start();
	}

	@AfterAll
	static void stopBackend() {
		backend.stop();
	}

	@BeforeEach
	void setUp() {
		backend.resetAll();
		authenticate(new TurnToken("turn-1", "motionparts", "conv-1", TurnToken.Channel.WEB_LOGGED,
				TurnToken.Agent.CLIENTAS, "user-test-1", TurnToken.Role.CLIENTE, "127.0.0.1",
				Instant.now().plusSeconds(300), TURN_TOKEN));
	}

	@AfterEach
	void tearDown() {
		SecurityContextHolder.clearContext();
	}

	@Test
	@DisplayName("buscarProductos: consulta el catalogo, copia el precio y reenvia el turn token")
	void buscarProductos() {
		backend.stubFor(get(urlPathEqualTo(PRODUCTS_PATH)).willReturn(okJson(PRODUCTS_JSON)));

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.ProductListResult result = tools(context)
					.buscarProductos("pastillas", null, null, "v-2", null, null, null, null, null, null, null, 50);

			assertThat(result.ok()).isTrue();
			assertThat(result.productos()).singleElement().satisfies(product -> {
				assertThat(product.id()).isEqualTo("665f1c2a9b1e4a0012ab34cd");
				assertThat(product.referencia()).isEqualTo("TEST-MP-BRAKE-001");
				assertThat(product.precio()).isEqualTo("$ 189.900,00");
				assertThat(product.stock()).isEqualTo(7);
				assertThat(product.estadoStock()).isEqualTo("disponible");
				assertThat(product.compatibilidadClaves()).contains("toyota_corolla_2020");
				assertThat(product.destacado()).isTrue();
			});
			assertThat(result.page().number()).isZero();

			backend.verify(getRequestedFor(urlPathEqualTo(PRODUCTS_PATH))
					.withHeader("X-Internal-Api-Key", equalTo(SERVICE_KEY))
					.withHeader("Authorization", equalTo("Bearer " + TURN_TOKEN))
					.withQueryParam("q", equalTo("pastillas"))
					.withQueryParam("vehiculo", equalTo("v-2"))
					.withQueryParam("page", equalTo("0"))
					.withQueryParam("size", equalTo("50"))
					.withQueryParam("sortBy", equalTo("name"))
					.withQueryParam("sortDir", equalTo("asc")));
		});
	}

	@Test
	@DisplayName("buscarProductos: el anio invalido no llega al backend")
	void buscarProductosValidatesYear() {
		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.ProductListResult result = tools(context)
					.buscarProductos(null, null, null, null, "Toyota", null, "20", null, null, null, null, null);

			assertThat(result.ok()).isFalse();
			assertThat(result.message()).contains("4 digitos");
			backend.verify(0, getRequestedFor(urlPathEqualTo(PRODUCTS_PATH)));
		});
	}

	@Test
	@DisplayName("consultarProducto: 404 se traduce a ok=false sin cuerpo crudo")
	void consultarProductoNotFound() {
		backend.stubFor(get(urlPathEqualTo(PRODUCTS_PATH + "/NO-EXISTE"))
				.willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
						.withBody("{\"detail\":\"No encontramos el producto solicitado.\",\"code\":\"PRODUCT_NOT_FOUND\"}")));

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.ProductDetailResult result = tools(context).consultarProducto("NO-EXISTE");

			assertThat(result.ok()).isFalse();
			assertThat(result.message()).isEqualTo("No encontre ese producto en el catalogo");
			assertThat(result.message()).doesNotContain("detail", "stack");
		});
	}

	@Test
	@DisplayName("consultarStock: devuelve el stock del sistema con origen y asOf")
	void consultarStock() {
		backend.stubFor(get(urlPathEqualTo(PRODUCTS_PATH + "/TEST-MP-BRAKE-001/stock"))
				.willReturn(okJson(STOCK_JSON)));

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.StockResult result = tools(context).consultarStock("TEST-MP-BRAKE-001");

			assertThat(result.ok()).isTrue();
			assertThat(result.stock().stock()).isEqualTo(7);
			assertThat(result.stock().estadoStock()).isEqualTo("disponible");
			assertThat(result.stock().fuente()).isEqualTo("MAIA_CACHE");
			assertThat(result.stock().asOf()).isEqualTo("2026-10-30T15:39:05-05:00");
		});
	}

	@Test
	@DisplayName("consultarCompatibilidad: mapea los vehiculos compatibles")
	void consultarCompatibilidad() {
		backend.stubFor(get(urlPathEqualTo(PRODUCTS_PATH + "/TEST-MP-BRAKE-001/compatibility"))
				.willReturn(okJson(COMPATIBILITY_JSON)));

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.CompatibilityResult result = tools(context)
					.consultarCompatibilidad("TEST-MP-BRAKE-001");

			assertThat(result.ok()).isTrue();
			assertThat(result.compatibilidad().vehiculos()).singleElement().satisfies(vehicle -> {
				assertThat(vehicle.marca()).isEqualTo("Toyota");
				assertThat(vehicle.modelo()).isEqualTo("Corolla");
				assertThat(vehicle.anio()).isEqualTo(2020);
				assertThat(vehicle.descripcion()).contains("Toyota Corolla 2020");
			});
		});
	}

	@Test
	@DisplayName("buscarVehiculo: exige la marca y filtra por los campos del vehiculo")
	void buscarVehiculo() {
		backend.stubFor(get(urlPathEqualTo(VEHICLES_PATH)).willReturn(okJson(VEHICLES_JSON)));

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.VehicleListResult missingBrand = tools(context)
					.buscarVehiculo(null, "Corolla", null, null, null, null, null);
			assertThat(missingBrand.ok()).isFalse();
			assertThat(missingBrand.message()).contains("marca");
			backend.verify(0, getRequestedFor(urlPathEqualTo(VEHICLES_PATH)));

			MotionPartsTools.VehicleListResult result = tools(context)
					.buscarVehiculo("Toyota", "Corolla", "2020", "1.8L", null, null, null);

			assertThat(result.ok()).isTrue();
			assertThat(result.vehiculos()).singleElement().satisfies(vehicle -> {
				assertThat(vehicle.descripcion()).contains("Toyota Corolla 2020");
				assertThat(vehicle.activo()).isTrue();
			});
			backend.verify(getRequestedFor(urlPathEqualTo(VEHICLES_PATH))
					.withQueryParam("marca", equalTo("Toyota"))
					.withQueryParam("modelo", equalTo("Corolla"))
					.withQueryParam("anio", equalTo("2020"))
					.withQueryParam("motor", equalTo("1.8L")));
		});
	}

	@Test
	@DisplayName("miGaraje: devuelve el garaje y marca el vehiculo activo")
	void miGaraje() {
		backend.stubFor(get(urlPathEqualTo(ME_CONTEXT_PATH)).willReturn(okJson(ME_CONTEXT_JSON)));

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.GarageResult result = tools(context).miGaraje();

			assertThat(result.ok()).isTrue();
			assertThat(result.nombre()).isEqualTo("Juan Perez");
			assertThat(result.vehiculoActivo()).contains("Hilux 2021");
			assertThat(result.vehiculos()).hasSize(2);
			assertThat(result.vehiculos()).filteredOn(MotionPartsTools.GarageVehicleSummary::activo)
					.singleElement().extracting(MotionPartsTools.GarageVehicleSummary::id).isEqualTo("v-2");
		});
	}

	@Test
	@DisplayName("miGaraje: un turno anonimo no llama al backend")
	void miGarajeAnonymous() {
		authenticate(new TurnToken("turn-1", "motionparts", "conv-1", TurnToken.Channel.WEB_WIDGET,
				TurnToken.Agent.CLIENTAS, null, null, null, Instant.now().plusSeconds(300), TURN_TOKEN));

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.GarageResult result = tools(context).miGaraje();

			assertThat(result.ok()).isFalse();
			assertThat(result.message()).contains("inicies sesion");
			backend.verify(0, getRequestedFor(urlPathEqualTo(ME_CONTEXT_PATH)));
		});
	}

	@Test
	@DisplayName("enlaces: construye las URLs del frontend y codifica la referencia")
	void links() {
		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools tools = tools(context);

			assertThat(tools.enlaceProducto("TEST-MP-BRAKE-001", null).url())
					.isEqualTo(FRONTEND_BASE + "/products/TEST-MP-BRAKE-001");
			assertThat(tools.enlaceProducto("Pastillas de freno", null).url())
					.isEqualTo(FRONTEND_BASE + "/products/Pastillas%20de%20freno");
			assertThat(tools.enlaceCarrito(null).url()).isEqualTo(FRONTEND_BASE + "/cart");
			assertThat(tools.enlaceCheckout(null).url()).isEqualTo(FRONTEND_BASE + "/checkout");
		});
	}

	@Test
	@DisplayName("enlaces: los exitosos se registran en el colector del turno, sin duplicar")
	void linksAreCollected() {
		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools tools = tools(context);
			SuggestedLinkCollector collector = new SuggestedLinkCollector();
			ToolContext toolContext = new ToolContext(
					Map.of(SuggestedLinkCollector.TOOL_CONTEXT_KEY, collector));

			tools.enlaceProducto("TEST-MP-BRAKE-001", toolContext);
			tools.enlaceProducto("TEST-MP-BRAKE-001", toolContext);
			tools.enlaceCarrito(toolContext);
			tools.enlaceCheckout(toolContext);

			assertThat(collector.links()).extracting(SuggestedLinkCollector.SuggestedLink::label)
					.containsExactly("Ver producto", "Ir al carrito", "Ir al checkout");
			assertThat(collector.links()).extracting(SuggestedLinkCollector.SuggestedLink::url)
					.containsExactly(FRONTEND_BASE + "/products/TEST-MP-BRAKE-001", FRONTEND_BASE + "/cart",
							FRONTEND_BASE + "/checkout");
		});
	}

	@Test
	@DisplayName("sin frontend configurado los enlaces no inventan una URL")
	void linksWithoutFrontendBase() {
		withBackend(backend.baseUrl(), "").run(context -> {
			MotionPartsTools.LinkResult result = tools(context).enlaceProducto("TEST-MP-BRAKE-001", null);

			assertThat(result.ok()).isFalse();
			assertThat(result.url()).isNull();
		});
	}

	@Test
	@DisplayName("si el backend no responde, ok=false sin excepcion")
	void mapsUnreachableBackend() {
		withBackend(closedPortUrl()).run(context -> {
			MotionPartsTools.ProductListResult result = tools(context)
					.buscarProductos("freno", null, null, null, null, null, null, null, null, null, null, null);

			assertThat(result.ok()).isFalse();
			assertThat(result.message()).isEqualTo("El sistema de repuestos no respondio en este momento");
			assertThat(result.productos()).isEmpty();
		});
	}

	@Test
	@DisplayName("sin turn token verificado no se llama al backend")
	void withoutTurnToken() {
		SecurityContextHolder.clearContext();

		withBackend(backend.baseUrl()).run(context -> {
			MotionPartsTools.ProductListResult result = tools(context)
					.buscarProductos("freno", null, null, null, null, null, null, null, null, null, null, null);

			assertThat(result.ok()).isFalse();
			assertThat(result.message()).contains("No se pudo identificar el turno");
			backend.verify(0, getRequestedFor(urlPathEqualTo(PRODUCTS_PATH)));
		});
	}

	private static MotionPartsTools tools(AssertableApplicationContext context) {
		return context.getBean(MotionPartsTools.class);
	}

	private static ApplicationContextRunner withBackend(String baseUrl) {
		return withBackend(baseUrl, FRONTEND_BASE);
	}

	private static ApplicationContextRunner withBackend(String baseUrl, String frontendBase) {
		return new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
				.withUserConfiguration(BackendClientConfig.class, ToolsConfig.class)
				.withPropertyValues("chatbot.backend.base-url=" + baseUrl,
						"chatbot.backend.internal-api-key=" + SERVICE_KEY, "chatbot.backend.connect-timeout=500ms",
						"chatbot.backend.read-timeout=2s", "chatbot.tenant.timezone=America/Bogota",
						"chatbot.tenant.currency=COP", "chatbot.tenant.locale=es-CO",
						"chatbot.agent.tools-profile=motionparts",
						"chatbot.frontend.base-url=" + frontendBase);
	}

	private static String closedPortUrl() {
		WireMockServer temporary = new WireMockServer(WireMockConfiguration.options().dynamicPort());
		temporary.start();
		String url = temporary.baseUrl();
		temporary.stop();
		return url;
	}

	private static void authenticate(TurnToken token) {
		SecurityContextHolder.getContext().setAuthentication(new TurnTokenAuthentication(token));
	}

}
