package com.pizzeria.esperadigital.service;

import com.pizzeria.esperadigital.entity.*;
import com.pizzeria.esperadigital.repository.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Capa de Servicio (Arquitectura MVC + DAO):
 * Concentra TODA la lógica de negocio del flujo de "Espera Digital":
 * 1. Ingreso a la cola virtual.
 * 2. Selección de mesa.
 * 3. Armado y confirmación del pedido (Pizza + Ingredientes).
 * 4. Tablero de cocina (KDS) y transición de estados.
 *
 * Los Controllers solo orquestan HTTP <-> Sesión <-> Servicio.
 * Esto cumple con el principio SOLID de Responsabilidad Única (SRP).
 */
@Service
public class PedidoService {

    public static final String ESTADO_ESPERANDO = "ESPERANDO";
    public static final String ESTADO_PROXIMO_TURNO = "PROXIMO_TURNO";
    public static final String ESTADO_MESA_LISTA = "MESA_LISTA";

    private static final String SESSION_CLIENTE_ID = "clienteId";
    private static final String SESSION_COLA_ID = "colaId";
    private static final String SESSION_MESA_ID = "mesaId";
    private static final String SESSION_PEDIDO_ID = "pedidoId";

    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ColaVirtualRepository colaVirtualRepository;
    @Autowired private MesaRepository mesaRepository;
    @Autowired private PizzaRepository pizzaRepository;
    @Autowired private IngredienteRepository ingredienteRepository;
    @Autowired private PedidoRepository pedidoRepository;
    @Autowired private TicketRepository ticketRepository;

    // ───────────────────────────────────────────────────────────
    // 1. COLA VIRTUAL
    // ───────────────────────────────────────────────────────────

    /**
     * Registra (o recupera) al cliente en la cola virtual y calcula
     * su posición real en base a cuántas personas ESPERANDO ingresaron antes.
     */
    @Transactional
    public ColaVirtual ingresarOContinuarEnCola(HttpSession session) {
        Long colaId = (Long) session.getAttribute(SESSION_COLA_ID);

        if (colaId != null) {
            Optional<ColaVirtual> existente = colaVirtualRepository.findById(colaId);
            if (existente.isPresent()) {
                ColaVirtual cv = existente.get();
                recalcularPosicion(cv);
                return cv;
            }
        }

        // Cliente nuevo (anónimo, identificado por su sesión de navegador)
        Cliente cliente = Cliente.builder()
                .nombre("Cliente-" + System.currentTimeMillis() % 100000)
                .telefono("S" + System.currentTimeMillis())
                .build();
        cliente = clienteRepository.save(cliente);

        ColaVirtual cv = ColaVirtual.builder()
                .cliente(cliente)
                .posicionActual(1)
                .tiempoEsperaEstimado(5)
                .estado(ESTADO_ESPERANDO)
                .build();
        cv = colaVirtualRepository.save(cv);
        recalcularPosicion(cv);

        session.setAttribute(SESSION_CLIENTE_ID, cliente.getId());
        session.setAttribute(SESSION_COLA_ID, cv.getId());
        return cv;
    }

    private void recalcularPosicion(ColaVirtual cv) {
        long posicion = colaVirtualRepository.countByEstadoAndFechaIngresoLessThanEqual(
                ESTADO_ESPERANDO, cv.getFechaIngreso() == null ? LocalDateTime.now() : cv.getFechaIngreso());
        if (posicion < 1) posicion = 1;
        cv.setPosicionActual((int) posicion);
        cv.setTiempoEsperaEstimado((int) posicion * 5); // heurística simple: 5 min por persona delante
        colaVirtualRepository.save(cv);
    }

    // ───────────────────────────────────────────────────────────
    // 2. SELECCIÓN DE MESA
    // ───────────────────────────────────────────────────────────

    public List<Mesa> mesasDisponibles() {
        return mesaRepository.findByDisponibleTrue();
    }

    @Transactional
    public Mesa seleccionarMesa(Long mesaId, HttpSession session) {
        Mesa mesa = mesaRepository.findById(mesaId)
                .orElseThrow(() -> new IllegalArgumentException("Mesa no encontrada: " + mesaId));
        mesa.setDisponible(false); // se reserva mientras se prepara el pedido
        mesaRepository.save(mesa);
        session.setAttribute(SESSION_MESA_ID, mesa.getId());

        Long colaId = (Long) session.getAttribute(SESSION_COLA_ID);
        if (colaId != null) {
            colaVirtualRepository.findById(colaId).ifPresent(cv -> {
                cv.setEstado(ESTADO_MESA_LISTA);
                colaVirtualRepository.save(cv);
            });
        }
        return mesa;
    }

    // ───────────────────────────────────────────────────────────
    // 3. PERSONALIZACIÓN Y CONFIRMACIÓN DE PEDIDO
    // ───────────────────────────────────────────────────────────

    public List<Pizza> pizzasDisponibles() {
        return pizzaRepository.findAll();
    }

    public List<Ingrediente> ingredientesDisponibles() {
        return ingredienteRepository.findAll();
    }

    /**
     * Crea el Pedido + DetallePedido + Ticket de forma transaccional.
     * Si el cliente no tiene aún sesión de cola, se le registra al vuelo.
     */
    @Transactional
    public Pedido confirmarPedido(String tamano, String tipoMasa, List<Long> ingredienteIds,
                                   Integer cantidad, HttpSession session) {

        if (cantidad == null || cantidad < 1) cantidad = 1;

        Pizza pizza = pizzaRepository.findFirstByTamanoIgnoreCaseAndTipoMasaIgnoreCase(tamano, tipoMasa)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No existe una pizza base para tamaño=" + tamano + " masa=" + tipoMasa));

        List<Ingrediente> extras = new ArrayList<>();
        if (ingredienteIds != null && !ingredienteIds.isEmpty()) {
            extras = ingredienteRepository.findAllById(ingredienteIds);
        }

        double precioExtras = extras.stream().mapToDouble(Ingrediente::getPrecioExtra).sum();
        double subtotal = (pizza.getPrecioBase() + precioExtras) * cantidad;

        Cliente cliente = obtenerOClienteDeSesion(session);
        Mesa mesa = obtenerMesaDeSesion(session);

        Pedido pedido = Pedido.builder()
                .cliente(cliente)
                .mesa(mesa)
                .estado(EstadoPedido.RECIBIDO)
                .total(subtotal)
                .tiempoEstimadoMinutos(estimarTiempoPreparacion(tamano))
                .build();

        DetallePedido detalle = DetallePedido.builder()
                .pedido(pedido)
                .pizza(pizza)
                .ingredientesExtra(extras)
                .cantidad(cantidad)
                .subtotal(subtotal)
                .build();

        pedido.getDetalles().add(detalle);
        pedido = pedidoRepository.save(pedido);

        Ticket ticket = Ticket.builder()
                .pedido(pedido)
                .codigo(generarCodigoTicket(pedido.getId()))
                .build();
        ticketRepository.save(ticket);

        session.setAttribute(SESSION_PEDIDO_ID, pedido.getId());
        return pedido;
    }

    private int estimarTiempoPreparacion(String tamano) {
        return switch (tamano == null ? "" : tamano.toUpperCase()) {
            case "FAMILIAR" -> 20;
            case "MEDIANA" -> 15;
            default -> 10; // PERSONAL u otros
        };
    }

    private String generarCodigoTicket(Long pedidoId) {
        return "TCK-" + String.format("%04d", pedidoId);
    }

    private Cliente obtenerOClienteDeSesion(HttpSession session) {
        Long clienteId = (Long) session.getAttribute(SESSION_CLIENTE_ID);
        if (clienteId != null) {
            Optional<Cliente> c = clienteRepository.findById(clienteId);
            if (c.isPresent()) return c.get();
        }
        Cliente nuevo = Cliente.builder()
                .nombre("Cliente-" + System.currentTimeMillis() % 100000)
                .telefono("S" + System.currentTimeMillis())
                .build();
        nuevo = clienteRepository.save(nuevo);
        session.setAttribute(SESSION_CLIENTE_ID, nuevo.getId());
        return nuevo;
    }

    private Mesa obtenerMesaDeSesion(HttpSession session) {
        Long mesaId = (Long) session.getAttribute(SESSION_MESA_ID);
        if (mesaId == null) return null;
        return mesaRepository.findById(mesaId).orElse(null);
    }

    public Optional<Pedido> obtenerPedidoDeSesion(HttpSession session) {
        Long pedidoId = (Long) session.getAttribute(SESSION_PEDIDO_ID);
        if (pedidoId == null) return Optional.empty();
        return pedidoRepository.findById(pedidoId);
    }

    public Optional<Ticket> obtenerTicketDePedido(Long pedidoId) {
        return ticketRepository.findByPedido_Id(pedidoId);
    }

    // ───────────────────────────────────────────────────────────
    // 4. KITCHEN DISPLAY SYSTEM (KDS) - COCINA
    // ───────────────────────────────────────────────────────────

    /**
     * Agrupa los pedidos activos (no entregados) por columna de tablero:
     * RECIBIDOS, EN_PREPARACION (incluye EN_HORNO), LISTOS.
     */
    public Map<String, List<Pedido>> pedidosParaCocina() {
        List<Pedido> activos = pedidoRepository.findAll().stream()
                .filter(p -> p.getEstado() != EstadoPedido.ENTREGADO)
                .sorted((a, b) -> a.getFechaPedido().compareTo(b.getFechaPedido()))
                .toList();

        Map<String, List<Pedido>> columnas = new LinkedHashMap<>();
        columnas.put("RECIBIDOS", new ArrayList<>());
        columnas.put("EN_PREPARACION", new ArrayList<>());
        columnas.put("LISTOS", new ArrayList<>());

        for (Pedido p : activos) {
            switch (p.getEstado()) {
                case RECIBIDO -> columnas.get("RECIBIDOS").add(p);
                case EN_PREPARACION, EN_HORNO -> columnas.get("EN_PREPARACION").add(p);
                case LISTO -> columnas.get("LISTOS").add(p);
                default -> { /* ENTREGADO ya fue filtrado */ }
            }
        }
        return columnas;
    }

    /**
     * Avanza el pedido al siguiente estado del flujo de cocina.
     * RECIBIDO -> EN_PREPARACION -> EN_HORNO -> LISTO -> ENTREGADO
     */
    @Transactional
    public Pedido avanzarEstado(Long pedidoId) {
        Pedido pedido = pedidoRepository.findById(pedidoId)
                .orElseThrow(() -> new IllegalArgumentException("Pedido no encontrado: " + pedidoId));

        EstadoPedido siguiente = switch (pedido.getEstado()) {
            case RECIBIDO -> EstadoPedido.EN_PREPARACION;
            case EN_PREPARACION -> EstadoPedido.EN_HORNO;
            case EN_HORNO -> EstadoPedido.LISTO;
            case LISTO -> EstadoPedido.ENTREGADO;
            case ENTREGADO -> EstadoPedido.ENTREGADO;
        };
        pedido.setEstado(siguiente);
        pedido = pedidoRepository.save(pedido);

        // Si se entrega, la mesa queda libre otra vez
        if (siguiente == EstadoPedido.ENTREGADO && pedido.getMesa() != null) {
            Mesa mesa = pedido.getMesa();
            mesa.setDisponible(true);
            mesaRepository.save(mesa);
        }
        return pedido;
    }
}
