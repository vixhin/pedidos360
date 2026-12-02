package cl.duoc.pedidos360.productos.service;

import cl.duoc.pedidos360.productos.dto.ProductoCreateDTO;
import cl.duoc.pedidos360.productos.dto.ProductoResponseDTO;
import cl.duoc.pedidos360.productos.entity.Favorito;
import cl.duoc.pedidos360.productos.entity.Producto;
import cl.duoc.pedidos360.productos.entity.Promocion;
import cl.duoc.pedidos360.productos.repository.FavoritoRepository;
import cl.duoc.pedidos360.productos.repository.ProductoRepository;
import cl.duoc.pedidos360.productos.repository.PromocionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class ProductoService {

    private static final Logger log = LoggerFactory.getLogger(ProductoService.class);

    private final ProductoRepository productoRepository;
    private final FavoritoRepository favoritoRepository;
    private final PromocionRepository promocionRepository;
    private final cl.duoc.pedidos360.productos.repository.StockReservaRepository stockReservaRepository;
    private final org.springframework.core.env.Environment environment;

    public ProductoService(ProductoRepository productoRepository,
                           FavoritoRepository favoritoRepository,
                           PromocionRepository promocionRepository,
                           cl.duoc.pedidos360.productos.repository.StockReservaRepository stockReservaRepository,
                           @org.springframework.beans.factory.annotation.Autowired(required = false) org.springframework.core.env.Environment environment) {
        this.productoRepository = productoRepository;
        this.favoritoRepository = favoritoRepository;
        this.promocionRepository = promocionRepository;
        this.stockReservaRepository = stockReservaRepository;
        this.environment = environment;
    }

    @Transactional
    public int importarCatalogoDesarrollo() {
        if (environment != null && !environment.matchesProfiles("dev")) {
            log.warn("[PRODUCTOS-SERVICE] Intento de importar catálogo semilla fuera de ambiente dev bloqueado.");
            throw new IllegalStateException("La importación de catálogo semilla sólo está disponible en perfil de desarrollo ('dev').");
        }

        if (productoRepository.count() > 0) {
            log.info("[PRODUCTOS-SERVICE] Catálogo ya contiene productos. No se reimportan para evitar duplicados.");
            return 0;
        }

        log.info("[PRODUCTOS-SERVICE] Importando explícitamente 26 productos de supermercado para desarrollo...");
        List<Producto> mockCatalog = Arrays.asList(
                    // LÁCTEOS Y HUEVOS
                    new Producto(null, "SUP-LAC-001", "Leche Entera Colun 1L", "LACTEOS_Y_HUEVOS", "Leche entera pasteurizada en caja 1 Litro", 1190.00, 150, "https://images.unsplash.com/photo-1563636619-e9143da7973b", 4.8, 20),
                    new Producto(null, "SUP-LAC-002", "Queso Gauda Soprole Laminado 250g", "LACTEOS_Y_HUEVOS", "Queso gauda mantecoso laminado 250 gramos", 2890.00, 80, "https://images.unsplash.com/photo-1486297678162-eb2a19b0a32d", 4.7, 20),
                    new Producto(null, "SUP-LAC-003", "Huevos Blancos L 12 Unidades", "LACTEOS_Y_HUEVOS", "Bandeja de 12 huevos frescos de gallina categoría L", 3490.00, 100, "https://images.unsplash.com/photo-1516448620398-c5f44bf9f441", 4.9, 15),
                    new Producto(null, "SUP-LAC-004", "Yogurt Batido Soprole Frutilla 120g", "LACTEOS_Y_HUEVOS", "Yogurt batido sabor frutilla 120g", 390.00, 200, "https://images.unsplash.com/photo-1571212515416-fef01fc43637", 4.6, 20),
                    new Producto(null, "SUP-LAC-005", "Mantequilla Colun Con Sal 250g", "LACTEOS_Y_HUEVOS", "Mantequilla tradicional pasteurizada con sal 250g", 2490.00, 60, "https://images.unsplash.com/photo-1589985270826-4b7bb135bc9d", 4.8, 20),

                    // ABARROTES
                    new Producto(null, "SUP-ABA-001", "Arroz Grado 1 Tucapel 1kg", "ABARROTES", "Arroz de grano largo ancho grado 1 paquete 1kg", 1590.00, 200, "https://images.unsplash.com/photo-1586201375761-83865001e31c", 4.9, 25),
                    new Producto(null, "SUP-ABA-002", "Aceite Vegetal Belmont 1L", "ABARROTES", "Aceite vegetal 100% puro 1 Litro", 2290.00, 120, "https://images.unsplash.com/photo-1474979266404-7eaacbcd87c5", 4.7, 25),
                    new Producto(null, "SUP-ABA-003", "Fideos Tallarines Lucchetti N°5 400g", "ABARROTES", "Pasta de sémola de trigo duro paquete 400g", 990.00, 180, "https://images.unsplash.com/photo-1621996346565-e3d5d6281358", 4.8, 20),
                    new Producto(null, "SUP-ABA-004", "Salsa de Tomate Carozzi Tuco Italiana 200g", "ABARROTES", "Salsa de tomate preparada estilo italiano sachet 200g", 690.00, 150, "https://images.unsplash.com/photo-1572449043416-55f4685c9bb7", 4.6, 20),
                    new Producto(null, "SUP-ABA-005", "Harina con Polvos de Hornear Selecta 1kg", "ABARROTES", "Harina de trigo con polvos de hornear 1kg", 1290.00, 110, "https://images.unsplash.com/photo-1509440159596-0249088772ff", 4.7, 25),
                    new Producto(null, "SUP-ABA-006", "Atún al Agua San José 160g", "ABARROTES", "Lomitos de atún en agua lomo entero 160g", 1390.00, 140, "https://images.unsplash.com/photo-1544551763-46a013bb70d5", 4.7, 20),
                    new Producto(null, "SUP-ABA-007", "Café Nescafé Tradición 170g", "ABARROTES", "Café instantáneo en frasco de vidrio 170g", 4990.00, 70, "https://images.unsplash.com/photo-1559056199-641a0ac8b55e", 4.8, 20),
                    new Producto(null, "SUP-ABA-008", "Azúcar Blanca Iansa 1kg", "ABARROTES", "Azúcar granulada refinada grado 1 paquete 1kg", 1190.00, 160, "https://images.unsplash.com/photo-1581441363689-1f3c3c414635", 4.8, 20),

                    // BEBIDAS
                    new Producto(null, "SUP-BEB-001", "Coca-Cola Sabor Original 2.5L", "BEBIDAS", "Bebida de fantasía gaseosa botella 2.5 Litros", 2490.00, 180, "https://images.unsplash.com/photo-1554866585-cd94860890b7", 4.8, 15),
                    new Producto(null, "SUP-BEB-002", "Agua Mineral Cachantun Sin Gas 1.5L", "BEBIDAS", "Agua mineral purificada sin gas 1.5 Litros", 990.00, 250, "https://images.unsplash.com/photo-1548839140-29a749e1bc4e", 4.9, 15),
                    new Producto(null, "SUP-BEB-003", "Néctar Watt's Durazno 1.5L", "BEBIDAS", "Jugo néctar sabor durazno tetra pack 1.5 Litros", 1490.00, 90, "https://images.unsplash.com/photo-1613478223719-2ab802602423", 4.7, 20),
                    new Producto(null, "SUP-BEB-004", "Cerveza Heineken Pack 6 Latas 354cc", "BEBIDAS", "Pack 6 latas cerveza premium lager 354cc", 5990.00, 85, "https://images.unsplash.com/photo-1608270586620-248524c67de9", 4.9, 20),

                    // FRUTAS Y VERDURAS
                    new Producto(null, "SUP-FRU-001", "Manzana Red Delicious 1kg", "FRUTAS_Y_VERDURAS", "Manzana roja dulce fresca por kilo", 1890.00, 110, "https://images.unsplash.com/photo-1560806887-1e4cd0b6cbd6", 4.8, 25),
                    new Producto(null, "SUP-FRU-002", "Plátano Importado 1kg", "FRUTAS_Y_VERDURAS", "Plátano cavendish fresco por kilo", 1390.00, 130, "https://images.unsplash.com/photo-1571771894821-ce9b6c11b08e", 4.8, 25),
                    new Producto(null, "SUP-FRU-003", "Tomate Larga Vida 1kg", "FRUTAS_Y_VERDURAS", "Tomate rojo seleccionado fresco por kilo", 1690.00, 95, "https://images.unsplash.com/photo-1592924357228-91a4daadcfea", 4.7, 25),

                    // CARNES Y PESCADOS
                    new Producto(null, "SUP-CAR-001", "Pechuga de Pollo Desosada Ariztía 1kg", "CARNES_Y_PESCADOS", "Pechuga de pollo deshuesada fresca al vacío 1kg", 5990.00, 60, "https://images.unsplash.com/photo-1604503468506-a8da13d82791", 4.9, 30),
                    new Producto(null, "SUP-CAR-002", "Lomo Vetado de Vacuno 1kg", "CARNES_Y_PESCADOS", "Corte de vacuno lomo vetado fresco por kilo", 12990.00, 35, "https://images.unsplash.com/photo-1558030006-450675393462", 4.9, 30),

                    // PANADERÍA
                    new Producto(null, "SUP-PAN-001", "Pan Molde Blanco Ideal 560g", "PANADERIA", "Pan de molde blanco extra suave en bolsa 560g", 2190.00, 90, "https://images.unsplash.com/photo-1509440159596-0249088772ff", 4.7, 20),

                    // LIMPIEZA
                    new Producto(null, "SUP-LIM-001", "Detergente Líquido Omo Multiacción 3L", "LIMPIEZA", "Detergente para ropa concentrado 3 Litros", 8990.00, 45, "https://images.unsplash.com/photo-1585421514284-efb74c2b69ba", 4.6, 25),
                    new Producto(null, "SUP-LIM-002", "Papel Higiénico Elite Doble Hoja 8 Rollos", "LIMPIEZA", "Pack 8 rollos papel higiénico doble hoja suave", 4590.00, 130, "https://images.unsplash.com/photo-1584556812952-905ffd0c611a", 4.8, 25),
                    new Producto(null, "SUP-LIM-003", "Lavaloza Cif Gel Limón 750ml", "LIMPIEZA", "Detergente concentrado lavaloza gel aroma limón 750ml", 1890.00, 110, "https://images.unsplash.com/photo-1585421514284-efb74c2b69ba", 4.7, 20)
            );
        List<Producto> guardados = productoRepository.saveAll(mockCatalog);
        log.info("[PRODUCTOS-SERVICE] 26 supermarket products seeded successfully via explicit dev import!");
        return guardados.size();
    }

    @Transactional(readOnly = true)
    public List<ProductoResponseDTO> obtenerTodos() {
        log.info("[PRODUCTOS-SERVICE] Listing all supermarket products");
        return productoRepository.findAll().stream()
                .map(ProductoResponseDTO::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ProductoResponseDTO obtenerPorId(Long id) {
        log.info("[PRODUCTOS-SERVICE] Fetching product ID={}", id);
        Producto p = productoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado con ID: " + id));
        return ProductoResponseDTO.fromEntity(p);
    }

    @Transactional(readOnly = true)
    public List<ProductoResponseDTO> obtenerPorCategoria(String categoria) {
        log.info("[PRODUCTOS-SERVICE] Filtering products by category={}", categoria);
        return productoRepository.findByCategoriaIgnoreCase(categoria).stream()
                .map(ProductoResponseDTO::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ProductoResponseDTO> buscarPorNombre(String nombre) {
        log.info("[PRODUCTOS-SERVICE] Searching products by term={}", nombre);
        if (nombre == null || nombre.trim().isEmpty()) {
            return obtenerTodos();
        }

        String rawTerm = nombre.trim().toLowerCase();
        String term = rawTerm;

        // Mapeo semántico de sinónimos habituales a categorías y términos
        if (rawTerm.contains("chela") || rawTerm.contains("gaseosa") || rawTerm.contains("refresco") || rawTerm.contains("bebida") || rawTerm.contains("jugo") || rawTerm.contains("cerveza")) {
            term = "BEBIDAS";
        } else if (rawTerm.contains("leche") || rawTerm.contains("queso") || rawTerm.contains("yogurt") || rawTerm.contains("huevo") || rawTerm.contains("lacteo")) {
            term = "LACTEOS";
        } else if (rawTerm.contains("carne") || rawTerm.contains("pollo") || rawTerm.contains("vacuno") || rawTerm.contains("asado") || rawTerm.contains("pescado")) {
            term = "CARNES";
        } else if (rawTerm.contains("pan") || rawTerm.contains("hallulla") || rawTerm.contains("marraqueta")) {
            term = "PANADERIA";
        } else if (rawTerm.contains("limpieza") || rawTerm.contains("cloro") || rawTerm.contains("detergente") || rawTerm.contains("aseo") || rawTerm.contains("papel")) {
            term = "LIMPIEZA";
        } else if (rawTerm.contains("fruta") || rawTerm.contains("verdura") || rawTerm.contains("tomate") || rawTerm.contains("manzana") || rawTerm.contains("platano")) {
            term = "FRUTAS";
        } else if (rawTerm.contains("arroz") || rawTerm.contains("fideos") || rawTerm.contains("aceite") || rawTerm.contains("harina") || rawTerm.contains("abarrotes")) {
            term = "ABARROTES";
        }

        // Primero las coincidencias directas con lo escrito; luego las de la categoría sugerida por el sinónimo
        List<Producto> resultados = new ArrayList<>(productoRepository.buscarPorTermino(rawTerm));
        if (!term.equals(rawTerm)) {
            for (Producto candidato : productoRepository.buscarPorTermino(term)) {
                boolean repetido = resultados.stream().anyMatch(r ->
                        r == candidato || (r.getId() != null && r.getId().equals(candidato.getId())));
                if (!repetido) {
                    resultados.add(candidato);
                }
            }
        }

        return resultados.stream()
                .map(ProductoResponseDTO::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional
    public ProductoResponseDTO crearProducto(ProductoCreateDTO dto) {
        log.info("[PRODUCTOS-SERVICE] Creating product SKU={} Name={}", dto.getSku(), dto.getNombre());
        if (productoRepository.findBySku(dto.getSku()).isPresent()) {
            log.warn("[PRODUCTOS-SERVICE] Duplicate SKU creation attempt: {}", dto.getSku());
            throw new RuntimeException("El SKU '" + dto.getSku() + "' ya se encuentra registrado");
        }

        Producto p = new Producto(
                null,
                dto.getSku(),
                dto.getNombre(),
                dto.getCategoria(),
                dto.getDescripcion(),
                dto.getPrecio(),
                dto.getStock(),
                dto.getImagenUrl(),
                dto.getRating() != null ? dto.getRating() : 4.8,
                dto.getDeliveryMinutes() != null ? dto.getDeliveryMinutes() : 25
        );

        Producto guardado = productoRepository.save(p);
        log.info("[PRODUCTOS-SERVICE] Product created successfully ID={} SKU={}", guardado.getId(), guardado.getSku());
        return ProductoResponseDTO.fromEntity(guardado);
    }

    @Transactional
    public ProductoResponseDTO actualizarProducto(Long id, ProductoCreateDTO dto) {
        log.info("[PRODUCTOS-SERVICE] Updating product ID={}", id);
        Producto p = productoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado con ID: " + id));

        if (!p.getSku().equalsIgnoreCase(dto.getSku()) &&
                productoRepository.findBySku(dto.getSku()).isPresent()) {
            throw new RuntimeException("El SKU '" + dto.getSku() + "' ya se encuentra registrado");
        }

        p.setSku(dto.getSku());
        p.setNombre(dto.getNombre());
        p.setCategoria(dto.getCategoria());
        p.setDescripcion(dto.getDescripcion());
        p.setPrecio(dto.getPrecio());
        p.setStock(dto.getStock());
        if (dto.getImagenUrl() != null) {
            p.setImagenUrl(dto.getImagenUrl());
        }
        if (dto.getRating() != null) {
            p.setRating(dto.getRating());
        }
        if (dto.getDeliveryMinutes() != null) {
            p.setDeliveryMinutes(dto.getDeliveryMinutes());
        }

        Producto actualizado = productoRepository.save(p);
        log.info("[PRODUCTOS-SERVICE] Product updated successfully ID={}", actualizado.getId());
        return ProductoResponseDTO.fromEntity(actualizado);
    }


    @Transactional
    public ProductoResponseDTO descontarStock(Long id, Integer cantidad) {
        log.info("[PRODUCTOS-SERVICE] Deducting stock for product ID={}, quantity={}", id, cantidad);
        Producto p = productoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado con ID: " + id));
        int cant = (cantidad != null && cantidad > 0) ? cantidad : 1;
        int nuevoStock = Math.max(0, (p.getStock() != null ? p.getStock() : 0) - cant);
        p.setStock(nuevoStock);
        Producto actualizado = productoRepository.save(p);
        log.info("[PRODUCTOS-SERVICE] Stock successfully deducted for ID={} (qty={}) remainingStock={}", id, cant, nuevoStock);
        return ProductoResponseDTO.fromEntity(actualizado);
    }

    @Transactional
    public void eliminar(Long id) {
        log.info("[PRODUCTOS-SERVICE] Deleting product ID={}", id);
        if (!productoRepository.existsById(id)) {
            throw new RuntimeException("Producto no encontrado con ID: " + id);
        }
        productoRepository.deleteById(id);
        log.info("[PRODUCTOS-SERVICE] Product deleted successfully ID={}", id);
    }

    // ─── FAVORITOS ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ProductoResponseDTO> obtenerFavoritosDeUsuario(Long usuarioId) {
        List<Favorito> favoritos = favoritoRepository.findByUsuarioId(usuarioId);
        if (favoritos.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> productoIds = favoritos.stream().map(Favorito::getProductoId).collect(Collectors.toList());
        return productoRepository.findAllById(productoIds).stream()
                .map(ProductoResponseDTO::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional
    public void agregarFavorito(Long usuarioId, Long productoId) {
        if (!productoRepository.existsById(productoId)) {
            throw new RuntimeException("Producto no existe con ID: " + productoId);
        }
        if (favoritoRepository.findByUsuarioIdAndProductoId(usuarioId, productoId).isEmpty()) {
            favoritoRepository.save(new Favorito(usuarioId, productoId));
            log.info("[PRODUCTOS-SERVICE] Favorite added for user={} product={}", usuarioId, productoId);
        }
    }

    @Transactional
    public void eliminarFavorito(Long usuarioId, Long productoId) {
        favoritoRepository.deleteByUsuarioIdAndProductoId(usuarioId, productoId);
        log.info("[PRODUCTOS-SERVICE] Favorite deleted for user={} product={}", usuarioId, productoId);
    }

    // ─── PROMOCIONES ────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Promocion> obtenerPromociones() {
        return promocionRepository.findByActivaTrue();
    }

    // ─── RESERVAS ATÓMICAS DE STOCK ────────────────────────────

    @Transactional
    public cl.duoc.pedidos360.productos.entity.StockReserva reservarStock(cl.duoc.pedidos360.productos.dto.ReservaStockRequestDTO request) {
        if (stockReservaRepository == null) {
            throw new IllegalStateException("Repositorio de reservas no configurado");
        }

        // Idempotencia: si la reserva ya existe, retornarla
        java.util.Optional<cl.duoc.pedidos360.productos.entity.StockReserva> existing =
                stockReservaRepository.findByReservaId(request.getReservaId());
        if (existing.isPresent()) {
            log.info("[PRODUCTOS-STOCK] Reserva {} ya existente (idempotencia).", request.getReservaId());
            return existing.get();
        }

        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("La solicitud de reserva debe contener al menos un producto.");
        }

        StringBuilder itemsJson = new StringBuilder("[");
        for (int i = 0; i < request.getItems().size(); i++) {
            cl.duoc.pedidos360.productos.dto.ItemReservaDTO item = request.getItems().get(i);
            int qty = (item.getCantidad() != null && item.getCantidad() > 0) ? item.getCantidad() : 1;
            int decremented = productoRepository.decrementarStockSiDisponible(item.getProductoId(), qty);
            if (decremented == 0) {
                log.warn("[PRODUCTOS-STOCK] Stock insuficiente para productoId={} solicitado={}", item.getProductoId(), qty);
                throw new IllegalStateException("Stock insuficiente para el producto ID: " + item.getProductoId());
            }
            if (i > 0) itemsJson.append(",");
            itemsJson.append(String.format("{\"productoId\":%d,\"cantidad\":%d}", item.getProductoId(), qty));
        }
        itemsJson.append("]");

        cl.duoc.pedidos360.productos.entity.StockReserva reserva =
                new cl.duoc.pedidos360.productos.entity.StockReserva(
                        request.getReservaId(),
                        request.getPedidoId(),
                        "RESERVADO",
                        itemsJson.toString(),
                        java.time.LocalDateTime.now().plusMinutes(30)
                );

        cl.duoc.pedidos360.productos.entity.StockReserva guardada = stockReservaRepository.save(reserva);
        log.info("[PRODUCTOS-STOCK] Reserva atómica {} completada exitosamente.", request.getReservaId());
        return guardada;
    }

    @Transactional
    public void liberarReserva(String reservaId) {
        if (stockReservaRepository == null) return;

        java.util.Optional<cl.duoc.pedidos360.productos.entity.StockReserva> existing =
                stockReservaRepository.findByReservaId(reservaId);
        if (existing.isEmpty()) {
            log.warn("[PRODUCTOS-STOCK] Solicitud de liberación para reserva {} no encontrada.", reservaId);
            return;
        }

        cl.duoc.pedidos360.productos.entity.StockReserva reserva = existing.get();
        if (!"RESERVADO".equalsIgnoreCase(reserva.getEstado())) {
            log.info("[PRODUCTOS-STOCK] Reserva {} ya se encuentra en estado {}. No requiere liberación.",
                    reservaId, reserva.getEstado());
            return;
        }

        // Parsear items y reponer stock
        String json = reserva.getItemsJson();
        if (json != null && json.startsWith("[") && json.endsWith("]")) {
            String content = json.substring(1, json.length() - 1);
            String[] items = content.split("},\\{");
            for (String raw : items) {
                String clean = raw.replace("{", "").replace("}", "");
                String[] parts = clean.split(",");
                Long prodId = null;
                Integer qty = null;
                for (String p : parts) {
                    if (p.contains("productoId")) {
                        prodId = Long.parseLong(p.split(":")[1].trim());
                    } else if (p.contains("cantidad")) {
                        qty = Integer.parseInt(p.split(":")[1].trim());
                    }
                }
                if (prodId != null && qty != null && qty > 0) {
                    productoRepository.incrementarStock(prodId, qty);
                }
            }
        }

        reserva.setEstado("LIBERADO");
        stockReservaRepository.save(reserva);
        log.info("[PRODUCTOS-STOCK] Reserva {} liberada exitosamente y stock repuesto.", reservaId);
    }
}
