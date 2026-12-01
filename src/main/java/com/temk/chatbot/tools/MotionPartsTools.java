package com.temk.chatbot.tools;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.security.core.AuthenticationException;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.backend.BackendException;
import com.temk.chatbot.backend.dto.motionparts.CompatibilityDto;
import com.temk.chatbot.backend.dto.motionparts.MeContextDto;
import com.temk.chatbot.backend.dto.motionparts.PageInfo;
import com.temk.chatbot.backend.dto.motionparts.ProductDto;
import com.temk.chatbot.backend.dto.motionparts.ProductPageDto;
import com.temk.chatbot.backend.dto.motionparts.StockDto;
import com.temk.chatbot.backend.dto.motionparts.VehicleDto;
import com.temk.chatbot.backend.dto.motionparts.VehiclePageDto;
import com.temk.chatbot.config.FrontendProperties;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.security.CurrentTurnToken;
import com.temk.chatbot.security.TurnToken;

/**
 * Herramientas de solo lectura del agente CLIENTAS para MotionParts (Toby, fase 1).
 *
 * <p>Son delgadas (AGENTS.md, seccion 8): validan la entrada, llaman a la API interna de MotionParts y
 * devuelven datos del sistema. Principios:
 * <ul>
 *   <li>precios, stock y compatibilidad salen <strong>solo</strong> de estas herramientas; nunca del
 *       modelo ni de RAG (R11);
 *   <li>el stock es cache de MAIA: se dice “segun el sistema” y se confirma en el checkout;
 *   <li>la identidad y el turn token salen del contexto de seguridad, no de los argumentos (R1);
 *   <li>si el backend falla, la herramienta devuelve {@code ok=false} con un mensaje publico; nunca
 *       inventa datos ni filtra el cuerpo del error (R8/R11).
 * </ul>
 */
public class MotionPartsTools implements AgentToolset {

	private static final Logger log = LoggerFactory.getLogger(MotionPartsTools.class);

	static final String PRODUCTS_PATH = "/api/internal/v1/products";

	static final String VEHICLES_PATH = "/api/internal/v1/vehicles";

	static final String ME_CONTEXT_PATH = "/api/internal/v1/me/context";

	static final int DEFAULT_PAGE_SIZE = 12;

	static final int MAX_PAGE_SIZE = 50;

	private static final String NO_TURN_MESSAGE = "No se pudo identificar el turno; pide a la persona que reintente";

	private static final String NO_IDENTITY_MESSAGE = "Para ver tu garaje necesito que inicies sesion en MotionParts";

	private final BackendClient backendClient;

	private final TenantProperties tenantProperties;

	private final FrontendProperties frontendProperties;

	public MotionPartsTools(BackendClient backendClient, TenantProperties tenantProperties,
			FrontendProperties frontendProperties) {
		this.backendClient = backendClient;
		this.tenantProperties = tenantProperties;
		this.frontendProperties = frontendProperties;
	}

	@Override
	public Object tools() {
		return this;
	}

	/**
	 * Busca productos del catalogo con filtros estructurados.
	 *
	 * @param consulta texto libre (nombre, referencia, codigo de barras)
	 * @param categoria id de categoria
	 * @param subcategoria id de subcategoria
	 * @param vehiculoId id del vehiculo (por ejemplo el del garaje)
	 * @param marca marca del vehiculo
	 * @param modelo modelo del vehiculo
	 * @param anio anio del vehiculo (4 digitos)
	 * @param motor motor del vehiculo
	 * @param version version del vehiculo
	 * @param precioMax precio maximo en COP
	 * @param page pagina (0 = primera)
	 * @param size tamano de pagina (1..50)
	 * @return lista paginada o {@code ok=false} con un mensaje publico
	 */
	@Tool(name = "buscarProductos",
			description = """
					Busca repuestos y accesorios en el catalogo de MotionParts. Usala cuando la persona
					pregunte por un producto, un precio o que opciones hay. Puedes filtrar por texto, por
					vehiculo (id del garaje) o por marca/modelo/anio/motor/version. Devuelve el id, la
					referencia, el precio formateado y el stock segun el sistema.""")
	public ProductListResult buscarProductos(
			@ToolParam(description = "texto libre: nombre, referencia o codigo de barras", required = false) String consulta,
			@ToolParam(description = "id de categoria", required = false) String categoria,
			@ToolParam(description = "id de subcategoria", required = false) String subcategoria,
			@ToolParam(description = "id del vehiculo (por ejemplo el del garaje)", required = false) String vehiculoId,
			@ToolParam(description = "marca del vehiculo, por ejemplo Toyota", required = false) String marca,
			@ToolParam(description = "modelo del vehiculo, por ejemplo Corolla", required = false) String modelo,
			@ToolParam(description = "anio del vehiculo, 4 digitos", required = false) String anio,
			@ToolParam(description = "motor del vehiculo, por ejemplo 1.8L", required = false) String motor,
			@ToolParam(description = "version del vehiculo", required = false) String version,
			@ToolParam(description = "precio maximo en COP", required = false) Double precioMax,
			@ToolParam(description = "pagina, 0 = primera", required = false) Integer page,
			@ToolParam(description = "tamano de pagina, 1..50", required = false) Integer size) {
		if (precioMax != null && precioMax < 0) {
			return new ProductListResult(false, "El precio maximo no puede ser negativo", List.of(), null);
		}
		if (StringUtils.hasText(anio) && !anio.trim().matches("\\d{4}")) {
			return new ProductListResult(false, "El anio del vehiculo debe tener 4 digitos", List.of(), null);
		}
		try {
			Map<String, Object> query = new LinkedHashMap<>();
			put(query, "q", consulta);
			put(query, "categoria", categoria);
			put(query, "subcategoria", subcategoria);
			put(query, "vehiculo", vehiculoId);
			put(query, "marca", marca);
			put(query, "modelo", modelo);
			put(query, "anio", anio);
			put(query, "motor", motor);
			put(query, "version", version);
			put(query, "precioMax", precioMax);
			query.put("page", page == null ? 0 : Math.max(0, page));
			query.put("size", clampSize(size));
			query.put("sortBy", "name");
			query.put("sortDir", "asc");

			ProductPageDto response = this.backendClient.get(PRODUCTS_PATH, query, turnToken(),
					ProductPageDto.class);
			List<ProductSummary> products = response.items() == null ? List.of()
					: response.items().stream().map(this::toSummary).toList();
			return new ProductListResult(true, null, products, response.page());
		}
		catch (BackendException ex) {
			log.warn("buscarProductos fallo: status={}", ex.status().orElse(0));
			return new ProductListResult(false, productFailure(ex), List.of(), null);
		}
		catch (AuthenticationException ex) {
			log.warn("buscarProductos sin turn token verificado");
			return new ProductListResult(false, NO_TURN_MESSAGE, List.of(), null);
		}
	}

	/**
	 * Detalle de un producto por id o referencia.
	 *
	 * @param idOrReference id de Mongo o referencia unica
	 * @return detalle con descripcion, imagenes y compatibilidad
	 */
	@Tool(name = "consultarProducto",
			description = """
					Devuelve el detalle de un producto del catalogo (descripcion, imagenes, precio,
					stock y compatibilidad). Usala despues de buscarProductos cuando la persona pida
					mas informacion de un producto concreto.""")
	public ProductDetailResult consultarProducto(
			@ToolParam(description = "id o referencia del producto") String idOrReference) {
		if (!StringUtils.hasText(idOrReference)) {
			return new ProductDetailResult(false, "Indica el producto que quieres consultar", null);
		}
		try {
			ProductDto product = this.backendClient.get(PRODUCTS_PATH + "/{id}", Map.of("id", idOrReference),
					Map.of(), turnToken(), ProductDto.class);
			return new ProductDetailResult(true, null, toDetail(product));
		}
		catch (BackendException ex) {
			log.warn("consultarProducto fallo: status={}", ex.status().orElse(0));
			return new ProductDetailResult(false, productFailure(ex), null);
		}
		catch (AuthenticationException ex) {
			log.warn("consultarProducto sin turn token verificado");
			return new ProductDetailResult(false, NO_TURN_MESSAGE, null);
		}
	}

	/**
	 * Stock de un producto.
	 *
	 * @param idOrReference id de Mongo o referencia unica
	 * @return stock, estado y origen (cache de MAIA) con su instante de lectura
	 */
	@Tool(name = "consultarStock",
			description = """
					Consulta el stock de un producto segun el sistema. El stock es una cache del ERP
					MAIA: dilo como dato del sistema y aclara que se confirma al pagar; nunca prometas
					disponibilidad exacta.""")
	public StockResult consultarStock(
			@ToolParam(description = "id o referencia del producto") String idOrReference) {
		if (!StringUtils.hasText(idOrReference)) {
			return new StockResult(false, "Indica el producto cuyo stock quieres consultar", null);
		}
		try {
			StockDto stock = this.backendClient.get(PRODUCTS_PATH + "/{id}/stock", Map.of("id", idOrReference),
					Map.of(), turnToken(), StockDto.class);
			return new StockResult(true, null, new StockInfo(stock.productId(), stock.reference(), stock.stock(),
					stockLabel(stock.stockStatus()), stock.source(), stock.asOf()));
		}
		catch (BackendException ex) {
			log.warn("consultarStock fallo: status={}", ex.status().orElse(0));
			return new StockResult(false, productFailure(ex), null);
		}
		catch (AuthenticationException ex) {
			log.warn("consultarStock sin turn token verificado");
			return new StockResult(false, NO_TURN_MESSAGE, null);
		}
	}

	/**
	 * Compatibilidad estructurada de un producto.
	 *
	 * @param idOrReference id o referencia del producto
	 * @return ids, claves y vehiculos activos compatibles
	 */
	@Tool(name = "consultarCompatibilidad",
			description = """
					Devuelve los vehiculos compatibles con un producto (marca, modelo, anio, motor y
					version). Usala cuando la persona pregunte si un repuesto le sirve para su carro.
					Si la lista viene vacia, no inventes compatibilidad: pide mas datos o deriva.""")
	public CompatibilityResult consultarCompatibilidad(
			@ToolParam(description = "id o referencia del producto") String idOrReference) {
		if (!StringUtils.hasText(idOrReference)) {
			return new CompatibilityResult(false, "Indica el producto que quieres comprobar", null);
		}
		try {
			CompatibilityDto compatibility = this.backendClient.get(PRODUCTS_PATH + "/{id}/compatibility",
					Map.of("id", idOrReference), Map.of(), turnToken(), CompatibilityDto.class);
			List<VehicleSummary> vehicles = compatibility.vehicles() == null ? List.of()
					: compatibility.vehicles().stream().map(this::toVehicle).toList();
			return new CompatibilityResult(true, null,
					new CompatibilityInfo(compatibility.productId(), compatibility.vehicleIds(),
							compatibility.vehicleKeys(), vehicles));
		}
		catch (BackendException ex) {
			log.warn("consultarCompatibilidad fallo: status={}", ex.status().orElse(0));
			return new CompatibilityResult(false, productFailure(ex), null);
		}
		catch (AuthenticationException ex) {
			log.warn("consultarCompatibilidad sin turn token verificado");
			return new CompatibilityResult(false, NO_TURN_MESSAGE, null);
		}
	}

	/**
	 * Busca vehiculos activos por marca/modelo/anio/motor/version.
	 *
	 * @param marca marca (obligatoria)
	 * @param modelo modelo
	 * @param anio anio (4 digitos)
	 * @param motor motor
	 * @param version version
	 * @param page pagina (0 = primera)
	 * @param size tamano de pagina (1..50)
	 * @return vehiculos que coinciden o {@code ok=false}
	 */
	@Tool(name = "buscarVehiculo",
			description = """
					Busca vehiculos activos por marca, modelo, anio, motor o version. Usala cuando la
					persona no tenga un vehiculo en el garaje o quiera comprobar que vehiculo tiene.
					La marca es obligatoria para no volcar todo el catalogo de vehiculos.""")
	public VehicleListResult buscarVehiculo(
			@ToolParam(description = "marca del vehiculo, por ejemplo Toyota") String marca,
			@ToolParam(description = "modelo del vehiculo, por ejemplo Corolla", required = false) String modelo,
			@ToolParam(description = "anio del vehiculo, 4 digitos", required = false) String anio,
			@ToolParam(description = "motor del vehiculo", required = false) String motor,
			@ToolParam(description = "version del vehiculo", required = false) String version,
			@ToolParam(description = "pagina, 0 = primera", required = false) Integer page,
			@ToolParam(description = "tamano de pagina, 1..50", required = false) Integer size) {
		if (!StringUtils.hasText(marca)) {
			return new VehicleListResult(false, "Indica al menos la marca del vehiculo", List.of(), null);
		}
		if (StringUtils.hasText(anio) && !anio.trim().matches("\\d{4}")) {
			return new VehicleListResult(false, "El anio del vehiculo debe tener 4 digitos", List.of(), null);
		}
		try {
			Map<String, Object> query = new LinkedHashMap<>();
			put(query, "marca", marca);
			put(query, "modelo", modelo);
			put(query, "anio", anio);
			put(query, "motor", motor);
			put(query, "version", version);
			query.put("page", page == null ? 0 : Math.max(0, page));
			query.put("size", clampSize(size));

			VehiclePageDto response = this.backendClient.get(VEHICLES_PATH, query, turnToken(),
					VehiclePageDto.class);
			List<VehicleSummary> vehicles = response.items() == null ? List.of()
					: response.items().stream().map(this::toVehicle).toList();
			return new VehicleListResult(true, null, vehicles, response.page());
		}
		catch (BackendException ex) {
			log.warn("buscarVehiculo fallo: status={}", ex.status().orElse(0));
			return new VehicleListResult(false, backendFailure(ex), List.of(), null);
		}
		catch (AuthenticationException ex) {
			log.warn("buscarVehiculo sin turn token verificado");
			return new VehicleListResult(false, NO_TURN_MESSAGE, List.of(), null);
		}
	}

	/**
	 * Garaje del cliente autenticado.
	 *
	 * @return identidad minima y vehiculos guardados, con el activo marcado
	 */
	@Tool(name = "miGaraje",
			description = """
					Devuelve el garaje del usuario autenticado: sus vehiculos guardados y cual es el
					activo. Usala para confirmar el vehiculo antes de buscar repuestos. Si la persona
					no ha iniciado sesion, no hay garaje y debes pedir marca/modelo/anio/motor/version.""")
	public GarageResult miGaraje() {
		TurnToken turnToken;
		try {
			turnToken = CurrentTurnToken.require();
		}
		catch (AuthenticationException ex) {
			log.warn("miGaraje sin turn token verificado");
			return new GarageResult(false, NO_TURN_MESSAGE, null, null, List.of());
		}
		if (turnToken.isAnonymous()) {
			return new GarageResult(false, NO_IDENTITY_MESSAGE, null, null, List.of());
		}
		try {
			MeContextDto context = this.backendClient.get(ME_CONTEXT_PATH, turnToken.rawToken(), MeContextDto.class);
			List<GarageVehicleSummary> vehicles = context.vehicles() == null ? List.of()
					: context.vehicles().stream().map(this::toGarageVehicle).toList();
			String displayName = context.identity() == null ? null : context.identity().displayName();
			String active = vehicles.stream().filter(GarageVehicleSummary::activo).findFirst()
					.map(GarageVehicleSummary::descripcion).orElse(null);
			return new GarageResult(true, null, displayName, active, vehicles);
		}
		catch (BackendException ex) {
			log.warn("miGaraje fallo: status={}", ex.status().orElse(0));
			int status = ex.status().orElse(0);
			String message = status == 401 || status == 403 ? NO_IDENTITY_MESSAGE : backendFailure(ex);
			return new GarageResult(false, message, null, null, List.of());
		}
	}

	/**
	 * Enlace al detalle de un producto en el frontend.
	 *
	 * <p>El enlace tambien se registra en {@link SuggestedLinkCollector} para que viaje en
	 * {@code reply.links}: la etiqueta la decide el codigo, no el modelo (R12).
	 *
	 * @param idOrReference id del producto (el que devuelve la busqueda)
	 * @param toolContext contexto del turno (lo inyecta Spring AI; puede ser {@code null} en pruebas)
	 * @return URL publica del detalle
	 */
	@Tool(name = "enlaceProducto",
			description = """
					Devuelve el enlace publico al detalle de un producto en la tienda. Usalo cuando la
					persona quiera verlo o comprarlo; no inventes URLs. Pasa el id del producto, no la
					referencia.""")
	public LinkResult enlaceProducto(
			@ToolParam(description = "id del producto (el que devuelve buscarProductos)") String idOrReference,
			ToolContext toolContext) {
		if (!StringUtils.hasText(idOrReference)) {
			return new LinkResult(false, "Indica el producto del que quieres el enlace", null);
		}
		if (!this.frontendProperties.isConfigured()) {
			return new LinkResult(false, "No tengo configurado el enlace de la tienda", null);
		}
		String url = UriComponentsBuilder.fromUriString(base()).pathSegment("products", idOrReference)
				.build().encode().toUriString();
		collect(toolContext, "Ver producto", url);
		return new LinkResult(true, null, url);
	}

	/**
	 * Enlace al carrito de la tienda.
	 *
	 * @param toolContext contexto del turno (lo inyecta Spring AI; puede ser {@code null} en pruebas)
	 * @return enlace al carrito
	 */
	@Tool(name = "enlaceCarrito",
			description = "Devuelve el enlace al carrito de la tienda para que la persona complete la compra.")
	public LinkResult enlaceCarrito(ToolContext toolContext) {
		return link("/cart", "Ir al carrito", toolContext);
	}

	/**
	 * Enlace al checkout de la tienda.
	 *
	 * @param toolContext contexto del turno (lo inyecta Spring AI; puede ser {@code null} en pruebas)
	 * @return enlace al checkout
	 */
	@Tool(name = "enlaceCheckout",
			description = "Devuelve el enlace al checkout de la tienda; el bot no cobra ni crea pedidos.")
	public LinkResult enlaceCheckout(ToolContext toolContext) {
		return link("/checkout", "Ir al checkout", toolContext);
	}

	private LinkResult link(String path, String label, ToolContext toolContext) {
		if (!this.frontendProperties.isConfigured()) {
			return new LinkResult(false, "No tengo configurado el enlace de la tienda", null);
		}
		String url = UriComponentsBuilder.fromUriString(base()).path(path).build().encode().toUriString();
		collect(toolContext, label, url);
		return new LinkResult(true, null, url);
	}

	private static void collect(ToolContext toolContext, String label, String url) {
		if (toolContext == null) {
			return;
		}
		Object collector = toolContext.getContext().get(SuggestedLinkCollector.TOOL_CONTEXT_KEY);
		if (collector instanceof SuggestedLinkCollector suggestedLinkCollector) {
			suggestedLinkCollector.add(label, url);
		}
	}

	private String base() {
		return this.frontendProperties.baseUrl().trim().replaceAll("/+$", "");
	}

	private ProductSummary toSummary(ProductDto product) {
		return new ProductSummary(product.id(), product.reference(), product.name(), formatPrice(product),
				product.stock(), stockLabel(product.stockStatus()), product.mainImage(),
				first(safeList(product.compatibleVehicleKeys()), 8), Boolean.TRUE.equals(product.featured()));
	}

	private ProductDetail toDetail(ProductDto product) {
		ProductDto.CompatibilityRef compatibility = product.compatibility();
		return new ProductDetail(product.id(), product.reference(), product.name(), product.description(),
				formatPrice(product), product.stock(), stockLabel(product.stockStatus()), product.mainImage(),
				safeList(product.gallery()), product.model3dUrl(), safeList(product.categoryIds()),
				safeList(product.subcategoryIds()),
				compatibility == null ? List.of() : first(safeList(compatibility.vehicleKeys()), 12),
				Boolean.TRUE.equals(product.featured()));
	}

	private VehicleSummary toVehicle(VehicleDto vehicle) {
		return new VehicleSummary(vehicle.id(), vehicle.brand(), vehicle.model(), vehicle.year(), vehicle.engine(),
				vehicle.fuel(), vehicle.transmission(), vehicle.version(), description(vehicle.brand(),
						vehicle.model(), vehicle.year(), vehicle.engine(), vehicle.version()),
				Boolean.TRUE.equals(vehicle.active()));
	}

	private GarageVehicleSummary toGarageVehicle(MeContextDto.GarageVehicle vehicle) {
		return new GarageVehicleSummary(vehicle.id(), vehicle.brand(), vehicle.model(), vehicle.year(), vehicle.engine(),
				vehicle.fuel(), vehicle.transmission(), vehicle.version(), description(vehicle.brand(),
						vehicle.model(), vehicle.year(), vehicle.engine(), vehicle.version()),
				Boolean.TRUE.equals(vehicle.active()));
	}

	private static String description(String brand, String model, Integer year, String engine, String version) {
		StringBuilder text = new StringBuilder();
		text.append(brand == null ? "" : brand).append(' ').append(model == null ? "" : model);
		if (year != null) {
			text.append(' ').append(year);
		}
		List<String> details = new ArrayList<>();
		if (StringUtils.hasText(engine)) {
			details.add(engine);
		}
		if (StringUtils.hasText(version)) {
			details.add(version);
		}
		if (!details.isEmpty()) {
			text.append(" (").append(String.join(", ", details)).append(')');
		}
		return text.toString().trim();
	}

	private String formatPrice(ProductDto product) {
		if (StringUtils.hasText(product.formattedPrice())) {
			return product.formattedPrice();
		}
		if (product.price() == null) {
			return null;
		}
		NumberFormat formatter = NumberFormat.getCurrencyInstance(this.tenantProperties.localeId());
		try {
			String currency = StringUtils.hasText(product.currency()) ? product.currency()
					: this.tenantProperties.currency();
			formatter.setCurrency(Currency.getInstance(currency));
		}
		catch (IllegalArgumentException ex) {
			// La moneda ya se valida al arrancar; si aun asi fallara, se usa el formato del locale.
		}
		return formatter.format(product.price());
	}

	private static String stockLabel(String stockStatus) {
		if (stockStatus == null) {
			return "sin dato";
		}
		return switch (stockStatus) {
			case "OUT_OF_STOCK" -> "agotado";
			case "LOW_STOCK" -> "stock bajo";
			case "IN_STOCK" -> "disponible";
			default -> "sin dato";
		};
	}

	private static List<String> safeList(List<String> values) {
		return values == null ? List.of() : values;
	}

	private static List<String> first(List<String> values, int max) {
		return values.size() <= max ? values : values.subList(0, max);
	}

	private static void put(Map<String, Object> query, String name, Object value) {
		if (value == null) {
			return;
		}
		if (value instanceof String text && !StringUtils.hasText(text)) {
			return;
		}
		query.put(name, value);
	}

	private static int clampSize(Integer size) {
		if (size == null) {
			return DEFAULT_PAGE_SIZE;
		}
		return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
	}

	private String turnToken() {
		return CurrentTurnToken.require().rawToken();
	}

	private static String productFailure(BackendException ex) {
		int status = ex.status().orElse(0);
		if (status == 404) {
			return "No encontre ese producto en el catalogo";
		}
		if (status == 401 || status == 403) {
			return "El sistema de repuestos rechazo la consulta";
		}
		return backendFailure(ex);
	}

	private static String backendFailure(BackendException ex) {
		if (ex.status().isEmpty()) {
			return "El sistema de repuestos no respondio en este momento";
		}
		return "El sistema de repuestos no pudo responder la consulta";
	}

	/** Resultado de {@link #buscarProductos}. */
	public record ProductListResult(boolean ok, String message, List<ProductSummary> productos, PageInfo page) {
	}

	/** Producto resumido para el modelo. */
	public record ProductSummary(String id, String referencia, String nombre, String precio, Integer stock,
			String estadoStock, String imagen, List<String> compatibilidadClaves, boolean destacado) {
	}

	/** Resultado de {@link #consultarProducto}. */
	public record ProductDetailResult(boolean ok, String message, ProductDetail producto) {
	}

	/** Detalle de un producto para el modelo. */
	public record ProductDetail(String id, String referencia, String nombre, String descripcion, String precio,
			Integer stock, String estadoStock, String imagen, List<String> galeria, String modelo3d,
			List<String> categorias, List<String> subcategorias, List<String> compatibilidadClaves,
			boolean destacado) {
	}

	/** Resultado de {@link #consultarStock}. */
	public record StockResult(boolean ok, String message, StockInfo stock) {
	}

	/** Stock del sistema con su origen y su instante de lectura. */
	public record StockInfo(String productId, String referencia, Integer stock, String estadoStock, String fuente,
			String asOf) {
	}

	/** Resultado de {@link #consultarCompatibilidad}. */
	public record CompatibilityResult(boolean ok, String message, CompatibilityInfo compatibilidad) {
	}

	/** Compatibilidad de un producto. */
	public record CompatibilityInfo(String productId, List<String> vehicleIds, List<String> vehicleKeys,
			List<VehicleSummary> vehiculos) {
	}

	/** Resultado de {@link #buscarVehiculo}. */
	public record VehicleListResult(boolean ok, String message, List<VehicleSummary> vehiculos, PageInfo page) {
	}

	/** Vehiculo para el modelo. */
	public record VehicleSummary(String id, String marca, String modelo, Integer anio, String motor,
			String combustible, String transmision, String version, String descripcion, boolean activo) {
	}

	/** Resultado de {@link #miGaraje}. */
	public record GarageResult(boolean ok, String message, String nombre, String vehiculoActivo,
			List<GarageVehicleSummary> vehiculos) {
	}

	/** Vehiculo del garaje para el modelo. */
	public record GarageVehicleSummary(String id, String marca, String modelo, Integer anio, String motor,
			String combustible, String transmision, String version, String descripcion, boolean activo) {
	}

	/** Resultado de las herramientas de enlace. */
	public record LinkResult(boolean ok, String message, String url) {
	}

}
