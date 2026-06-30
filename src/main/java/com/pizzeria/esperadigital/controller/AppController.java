package com.pizzeria.esperadigital.controller;

import com.pizzeria.esperadigital.entity.ColaVirtual;
import com.pizzeria.esperadigital.entity.Mesa;
import com.pizzeria.esperadigital.entity.Pedido;
import com.pizzeria.esperadigital.entity.Ticket;
import com.pizzeria.esperadigital.repository.ClienteRepository;
import com.pizzeria.esperadigital.repository.PedidoRepository;
import com.pizzeria.esperadigital.service.PedidoService;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Controlador principal del flujo de cliente (QR -> Cola -> Mesa -> Pedido -> Ticket)
 * y de los tableros internos (Cocina, Admin).
 *
 * Toda la lógica de negocio vive en {@link PedidoService} (capa de Servicio),
 * este Controller solo se encarga de orquestar HTTP <-> Sesión <-> Vista.
 */
@Controller
public class AppController {

    @Autowired private PedidoService pedidoService;
    @Autowired private PedidoRepository pedidoRepository;
    @Autowired private ClienteRepository clienteRepository;

    // ────────────────────────────────────────────────────────────
    // 1. Pantalla Bienvenida QR  →  /
    // ────────────────────────────────────────────────────────────
    @GetMapping("/")
    public String index() {
        return "index";
    }

    // ────────────────────────────────────────────────────────────
    // 2. Cola Virtual  →  /cola
    //    Registra al cliente (o recupera su turno) y calcula
    //    su posición real en base a los datos guardados en BD.
    // ────────────────────────────────────────────────────────────
    @GetMapping("/cola")
    public String cola(Model model, HttpSession session) {
        ColaVirtual cv = pedidoService.ingresarOContinuarEnCola(session);
        model.addAttribute("posicion", cv.getPosicionActual());
        model.addAttribute("tiempoEspera", cv.getTiempoEsperaEstimado());
        return "cola";
    }

    // ────────────────────────────────────────────────────────────
    // 3. Selección de Mesa  →  /mesas
    // ────────────────────────────────────────────────────────────
    @GetMapping("/mesas")
    public String mesas(Model model) {
        model.addAttribute("mesas", pedidoService.mesasDisponibles());
        return "mesas";
    }

    @PostMapping("/mesas/seleccionar")
    public String seleccionarMesa(@RequestParam("mesaId") Long mesaId, HttpSession session) {
        pedidoService.seleccionarMesa(mesaId, session);
        return "redirect:/personalizar";
    }

    // ────────────────────────────────────────────────────────────
    // 4. Personalización de Pizza  →  /personalizar
    // ────────────────────────────────────────────────────────────
    @GetMapping("/personalizar")
    public String personalizar(Model model) {
        model.addAttribute("ingredientes", pedidoService.ingredientesDisponibles());
        model.addAttribute("pizzas", pedidoService.pizzasDisponibles());
        return "personalizar";
    }

    // ────────────────────────────────────────────────────────────
    // 5. Confirmación de Pedido  →  POST /confirmar
    //    Crea Pedido + DetallePedido + Ticket de verdad en BD.
    // ────────────────────────────────────────────────────────────
    @PostMapping("/confirmar")
    public String confirmar(@RequestParam("tamano") String tamano,
                             @RequestParam("masa") String masa,
                             @RequestParam(value = "ingredientes", required = false) List<Long> ingredientes,
                             @RequestParam(value = "cantidad", required = false, defaultValue = "1") Integer cantidad,
                             HttpSession session) {
        pedidoService.confirmarPedido(tamano, masa, ingredientes, cantidad, session);
        return "redirect:/ticket";
    }

    @GetMapping("/ticket")
    public String ticket(Model model, HttpSession session) {
        Optional<Pedido> pedidoOpt = pedidoService.obtenerPedidoDeSesion(session);
        if (pedidoOpt.isEmpty()) {
            return "redirect:/personalizar";
        }
        Pedido pedido = pedidoOpt.get();
        Ticket ticket = pedidoService.obtenerTicketDePedido(pedido.getId()).orElse(null);

        model.addAttribute("pedido", pedido);
        model.addAttribute("ticket", ticket);
        return "ticket";
    }

    // ────────────────────────────────────────────────────────────
    // 6. Dashboard Cocina (KDS)  →  /cocina
    // ────────────────────────────────────────────────────────────
    @GetMapping("/cocina")
    public String cocina(Model model) {
        Map<String, List<Pedido>> columnas = pedidoService.pedidosParaCocina();
        model.addAttribute("recibidos", columnas.get("RECIBIDOS"));
        model.addAttribute("enPreparacion", columnas.get("EN_PREPARACION"));
        model.addAttribute("listos", columnas.get("LISTOS"));
        return "cocina";
    }

    @PostMapping("/cocina/avanzar/{id}")
    public String avanzarPedido(@PathVariable("id") Long id) {
        pedidoService.avanzarEstado(id);
        return "redirect:/cocina";
    }

    // ────────────────────────────────────────────────────────────
    // 7. Dashboard Administrador  →  /admin
    //    Aquí se calculan TODOS los datos reales para el dashboard
    // ────────────────────────────────────────────────────────────
    @GetMapping("/admin")
    public String admin(Model model) {

        // ── Rango de fechas ──────────────────────────────────────
        LocalDateTime inicioDia  = LocalDate.now().atStartOfDay();           // hoy 00:00
        LocalDateTime finDia     = inicioDia.plusDays(1).minusSeconds(1);    // hoy 23:59:59
        LocalDateTime inicioAyer = inicioDia.minusDays(1);                   // ayer 00:00
        LocalDateTime finAyer    = inicioDia.minusSeconds(1);                // ayer 23:59:59

        // ── KPI 1: Total de clientes registrados ─────────────────
        long totalClientes = clienteRepository.count();
        model.addAttribute("totalClientes", totalClientes);

        // ── KPI 2: Pedidos procesados hoy ────────────────────────
        long pedidosHoy  = pedidoRepository.countByFechaPedidoBetween(inicioDia, finDia);
        long pedidosAyer = pedidoRepository.countByFechaPedidoBetween(inicioAyer, finAyer);
        model.addAttribute("totalPedidos", pedidosHoy);

        String cambioPedidos = calcularCambio(pedidosHoy, pedidosAyer);
        model.addAttribute("cambioPedidos", cambioPedidos);
        model.addAttribute("cambioPedidosPositivo", pedidosHoy >= pedidosAyer);

        // ── KPI 3: Ventas del día ─────────────────────────────────
        Double ventasHoyRaw  = pedidoRepository.sumTotalByFechaPedidoBetween(inicioDia, finDia);
        Double ventasAyerRaw = pedidoRepository.sumTotalByFechaPedidoBetween(inicioAyer, finAyer);
        double ventasHoy  = ventasHoyRaw  == null ? 0d : ventasHoyRaw;
        double ventasAyer = ventasAyerRaw == null ? 0d : ventasAyerRaw;
        model.addAttribute("ventasDia", String.format("S/ %.2f", ventasHoy));

        String cambioVentas = calcularCambio((long) ventasHoy, (long) ventasAyer);
        model.addAttribute("cambioVentas", cambioVentas);
        model.addAttribute("cambioVentasPositivo", ventasHoy >= ventasAyer);

        // ── Donut: pedidos agrupados por ubicación de mesa ────────
        List<Object[]> rawUbicacion = pedidoRepository.countGroupByUbicacion(inicioDia, finDia);
        Map<String, Long> pedidosPorUbicacion = new LinkedHashMap<>();
        for (Object[] row : rawUbicacion) {
            pedidosPorUbicacion.put((String) row[0], (Long) row[1]);
        }
        model.addAttribute("pedidosPorUbicacion", pedidosPorUbicacion);

        StringBuilder labelsJson  = new StringBuilder("[");
        StringBuilder seriesJson  = new StringBuilder("[");
        pedidosPorUbicacion.forEach((ubicacion, cantidad) -> {
            labelsJson.append("'").append(ubicacion).append("',");
            seriesJson.append(cantidad).append(",");
        });
        if (labelsJson.length() > 1)  labelsJson.setLength(labelsJson.length() - 1);
        if (seriesJson.length() > 1)  seriesJson.setLength(seriesJson.length() - 1);
        labelsJson.append("]");
        seriesJson.append("]");
        model.addAttribute("donutLabels",  labelsJson.toString());
        model.addAttribute("donutSeries",  seriesJson.toString());

        // ── Tabla: Últimos 5 pedidos ──────────────────────────────
        List<Pedido> ultimosPedidos = pedidoRepository.findTop5ByOrderByFechaPedidoDesc();
        model.addAttribute("ultimosPedidos", ultimosPedidos);

        return "admin";
    }

    // ── Helper: calcula el % de cambio entre dos valores ──────────
    private String calcularCambio(long actual, long anterior) {
        if (anterior == 0) return actual > 0 ? "+100%" : "0%";
        long diff = ((actual - anterior) * 100) / anterior;
        return (diff >= 0 ? "+" : "") + diff + "% vs ayer";
    }
}
