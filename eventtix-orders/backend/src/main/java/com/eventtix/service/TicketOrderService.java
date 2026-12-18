package com.eventtix.service;

import com.eventtix.dto.CreateOrderRequest;
import com.eventtix.exception.ApiException;
import com.eventtix.model.Event;
import com.eventtix.model.OrderStatus;
import com.eventtix.model.TicketAddition;
import com.eventtix.model.TicketOrder;
import com.eventtix.model.TicketType;
import com.eventtix.repository.EventRepository;
import com.eventtix.repository.TicketAdditionRepository;
import com.eventtix.repository.TicketOrderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TicketOrderService {
  public static final int MAX_TICKETS_PER_ORDER = 6;
  private static final int MIN_DAYS_BEFORE_CANCELLATION = 3;
  private static final int DEFAULT_PAGE = 1;
  private static final int DEFAULT_PAGE_SIZE = 10;
  private static final int MAX_PAGE_SIZE = 50;
  private static final int MAX_ADDITIONS_PER_ORDER = 2;
  private static final int FULL_PRICE_TICKETS_PER_ADDITION = 2;
  private static final int DISCOUNTED_TICKET_PERCENT = 85;
  private static final String DISCOUNT_CODE = "TIX10";
  private static final int DISCOUNT_PERCENT = 10;
  private static final int MAX_DISCOUNT = 150_000;
  private static final List<OrderStatus> HOLDING_STATUSES = List.of(OrderStatus.PENDING, OrderStatus.PAID);

  private final TicketOrderRepository orderRepository;
  private final TicketAdditionRepository additionRepository;
  private final EventRepository eventRepository;
  private final String configuredToday;

  public TicketOrderService(
      TicketOrderRepository orderRepository,
      TicketAdditionRepository additionRepository,
      EventRepository eventRepository,
      @Value("${eventtix.today:2026-12-19}") String configuredToday) {
    this.orderRepository = orderRepository;
    this.additionRepository = additionRepository;
    this.eventRepository = eventRepository;
    this.configuredToday = configuredToday;
  }

  public LocalDate getToday() {
    return LocalDate.parse(configuredToday);
  }

  private TicketType parseTicketType(String rawTicketType) {
    try {
      return TicketType.valueOf(rawTicketType);
    } catch (IllegalArgumentException | NullPointerException ex) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "ticketType must be STANDARD or VIP");
    }
  }

  public List<Event> listEvents() {
    return eventRepository.findAllByOrderByIdAsc();
  }

  private int parsePositiveInteger(String rawValue, int defaultValue, String fieldName) {
    if (rawValue == null) {
      return defaultValue;
    }

    try {
      int value = Integer.parseInt(rawValue);
      if (value < 1) {
        throw new NumberFormatException();
      }
      return value;
    } catch (NumberFormatException ex) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " must be a positive integer");
    }
  }

  public Map<String, Object> listOrders(String statusFilter, String ticketTypeFilter, String pageValue, String sizeValue) {
    int page = parsePositiveInteger(pageValue, DEFAULT_PAGE, "page");
    int size = parsePositiveInteger(sizeValue, DEFAULT_PAGE_SIZE, "size");
    if (size > MAX_PAGE_SIZE) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "size must be between 1 and 50");
    }

    OrderStatus status = null;
    if (statusFilter != null && !statusFilter.isEmpty()) {
      try {
        status = OrderStatus.valueOf(statusFilter);
      } catch (IllegalArgumentException ex) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid status filter");
      }
    }

    TicketType ticketType = null;
    if (ticketTypeFilter != null && !ticketTypeFilter.isEmpty()) {
      ticketType = parseTicketType(ticketTypeFilter);
    }

    List<TicketOrder> orders = orderRepository.findAllByOrderByIdAsc();
    if (status != null) {
      final OrderStatus targetStatus = status;
      orders = orders.stream().filter(o -> o.getStatus() == targetStatus).toList();
    }
    if (ticketType != null) {
      final TicketType targetTicketType = ticketType;
      orders = orders.stream().filter(o -> o.getTicketType() == targetTicketType).toList();
    }

    int totalItems = orders.size();
    int totalPages = totalItems == 0 ? 0 : (int) Math.ceil((double) totalItems / size);
    long fromIndex = (long) (page - 1) * size;
    List<TicketOrder> pageItems = fromIndex >= totalItems
        ? List.of()
        : orders.subList((int) fromIndex, (int) Math.min(fromIndex + size, totalItems));

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("orders", pageItems);
    result.put("page", page);
    result.put("size", size);
    result.put("totalItems", totalItems);
    result.put("totalPages", totalPages);
    return result;
  }

  public TicketOrder cancelOrder(Long orderId) {
    TicketOrder order = orderRepository.findById(orderId)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
    long daysUntilEvent = ChronoUnit.DAYS.between(getToday(), order.getEvent().getEventDate());
    if (daysUntilEvent < MIN_DAYS_BEFORE_CANCELLATION) {
      throw new ApiException(HttpStatus.CONFLICT, "Orders can only be cancelled at least 3 days before the event");
    }

    if (order.getStatus() == OrderStatus.PAID && order.getEvent().isRescheduled()) {
      order.setRefundAmount(order.getFinalAmount());
    } else if (order.getStatus() != OrderStatus.PENDING) {
      throw new ApiException(HttpStatus.CONFLICT, "Only pending orders can be cancelled");
    }

    order.setStatus(OrderStatus.CANCELLED);
    return orderRepository.save(order);
  }

  public TicketOrder payOrder(Long orderId, JsonNode request) {
    TicketOrder order = orderRepository.findById(orderId)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
    if (order.getStatus() != OrderStatus.PENDING) {
      throw new ApiException(HttpStatus.CONFLICT, "Only pending orders can be paid");
    }
    if (order.getEvent().getEventDate().isBefore(getToday())) {
      throw new ApiException(HttpStatus.CONFLICT, "The event is already over");
    }

    String discountCode = null;
    if (request != null) {
      if (!request.isObject()) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid payment request");
      }
      JsonNode discountCodeNode = request.get("discountCode");
      if (discountCodeNode != null && !discountCodeNode.isNull()) {
        if (!discountCodeNode.isTextual()) {
          throw new ApiException(HttpStatus.BAD_REQUEST, "discountCode must be TIX10 or empty");
        }
        String requestedCode = discountCodeNode.textValue();
        if (!requestedCode.isEmpty()) {
          if (!DISCOUNT_CODE.equals(requestedCode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid discount code");
          }
          if (order.getQuantity() < 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TIX10 requires at least 2 tickets");
          }
          discountCode = requestedCode;
        }
      }
    }

    int subtotal = order.getTicketAmount() + order.getAddedFee();
    int discount = discountCode == null
        ? 0
        : (int) Math.min((long) subtotal * DISCOUNT_PERCENT / 100, MAX_DISCOUNT);
    order.setDiscountCode(discountCode);
    order.setDiscount(discount);
    order.setFinalAmount(subtotal - discount);
    order.setPaidDate(getToday());
    order.setStatus(OrderStatus.PAID);
    return orderRepository.save(order);
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getSalesReport(String fromValue, String toValue) {
    LocalDate fromDate = parseReportDate(fromValue, "from");
    LocalDate toDate = parseReportDate(toValue, "to");
    if (fromDate.isAfter(toDate)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "from must be on or before to");
    }

    List<TicketOrder> paidOrders = orderRepository.findByStatusAndPaidDateBetweenOrderByIdAsc(
        OrderStatus.PAID, fromDate, toDate);
    long discountedOrders = paidOrders.stream().filter(order -> order.getDiscount() > 0).count();
    long totalOrders = paidOrders.size();
    int discountUsageRate = totalOrders == 0
        ? 0
        : (int) Math.round((double) discountedOrders * 100 / totalOrders);
    long totalRevenue = paidOrders.stream().mapToLong(TicketOrder::getFinalAmount).sum();

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("from", fromDate);
    result.put("to", toDate);
    result.put("totalOrders", totalOrders);
    result.put("discountedOrders", discountedOrders);
    result.put("discountUsageRate", discountUsageRate);
    result.put("totalRevenue", totalRevenue);
    return result;
  }

  private LocalDate parseReportDate(String value, String fieldName) {
    if (value == null || value.isEmpty()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " is required in YYYY-MM-DD format");
    }
    try {
      return LocalDate.parse(value);
    } catch (DateTimeParseException ex) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " must be a valid YYYY-MM-DD date");
    }
  }

  @Transactional(readOnly = true)
  public Map<String, Object> getOrderDetails(Long orderId) {
    TicketOrder order = orderRepository.findById(orderId)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("order", order);
    result.put("history", additionRepository.findByOrder_IdOrderByIdAsc(orderId));
    return result;
  }

  @Transactional
  public Map<String, Object> addTickets(Long orderId, JsonNode request) {
    if (request == null || !request.isObject()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "addedTickets must be an integer from 1 to 6");
    }
    JsonNode addedTicketsNode = request.get("addedTickets");
    if (addedTicketsNode == null || !addedTicketsNode.isIntegralNumber() || !addedTicketsNode.canConvertToInt()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "addedTickets must be an integer from 1 to 6");
    }
    int addedTickets = addedTicketsNode.intValue();
    if (addedTickets < 1 || addedTickets > MAX_TICKETS_PER_ORDER) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "addedTickets must be an integer from 1 to 6");
    }

    TicketOrder order = orderRepository.findById(orderId)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
    if (order.getStatus() != OrderStatus.PENDING) {
      throw new ApiException(HttpStatus.CONFLICT, "Only pending orders can have tickets added");
    }
    if (!order.getEvent().getEventDate().isAfter(getToday())) {
      throw new ApiException(HttpStatus.CONFLICT, "Tickets can only be added before the event date");
    }
    if (order.getAddCount() >= MAX_ADDITIONS_PER_ORDER) {
      throw new ApiException(HttpStatus.CONFLICT, "The order has reached the maximum number of ticket additions");
    }
    if (countHeldTickets(order.getEvent().getId(), order.getTicketType()) + addedTickets
        > order.getEvent().capacityFor(order.getTicketType())) {
      throw new ApiException(HttpStatus.CONFLICT, "Not enough " + order.getTicketType() + " seats left for this event");
    }

    int oldQuantity = order.getQuantity();
    int newQuantity = oldQuantity + addedTickets;
    int unitPrice = order.getEvent().priceFor(order.getTicketType());
    int fullPriceCount = Math.min(addedTickets, FULL_PRICE_TICKETS_PER_ADDITION);
    int discountedCount = Math.max(0, addedTickets - FULL_PRICE_TICKETS_PER_ADDITION);
    int fee = fullPriceCount * unitPrice + discountedCount * unitPrice * DISCOUNTED_TICKET_PERCENT / 100;

    order.setQuantity(newQuantity);
    order.setAddCount(order.getAddCount() + 1);
    order.setAddedFee(order.getAddedFee() + fee);
    orderRepository.save(order);

    TicketAddition addition = new TicketAddition();
    addition.setOrder(order);
    addition.setPreviousQuantity(oldQuantity);
    addition.setNewQuantity(newQuantity);
    addition.setAddedTickets(addedTickets);
    addition.setFee(fee);
    addition.setAddedDate(getToday());
    additionRepository.save(addition);

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("order", order);
    result.put("fee", fee);
    result.put("history", additionRepository.findByOrder_IdOrderByIdAsc(orderId));
    return result;
  }

  /** Tickets held by PENDING and PAID orders of one event and one ticket type. */
  private int countHeldTickets(Long eventId, TicketType ticketType) {
    return orderRepository.findByEventIdAndTicketTypeAndStatusIn(eventId, ticketType, HOLDING_STATUSES).stream()
        .mapToInt(TicketOrder::getQuantity)
        .sum();
  }

  public TicketOrder createOrder(CreateOrderRequest request) {
    if (request == null || request.getCustomerName() == null || request.getCustomerName().isBlank()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "customerName is required");
    }
    if (request.getEventId() == null) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "eventId is required");
    }
    TicketType ticketType = parseTicketType(request.getTicketType());
    Integer quantity = request.getQuantity();
    if (quantity == null || quantity < 1 || quantity > MAX_TICKETS_PER_ORDER) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "quantity must be a whole number from 1 to 6");
    }
    Event event = eventRepository.findById(request.getEventId())
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Event not found"));
    if (event.getEventDate().isBefore(getToday())) {
      throw new ApiException(HttpStatus.CONFLICT, "The event is already over");
    }
    if (countHeldTickets(event.getId(), ticketType) + quantity > event.capacityFor(ticketType)) {
      throw new ApiException(HttpStatus.CONFLICT, "Not enough " + ticketType + " seats left for this event");
    }

    TicketOrder order = new TicketOrder();
    order.setEvent(event);
    order.setCustomerName(request.getCustomerName().trim());
    order.setTicketType(ticketType);
    order.setQuantity(quantity);
    order.setTicketAmount(quantity * event.priceFor(ticketType));
    order.setStatus(OrderStatus.PENDING);
    return orderRepository.save(order);
  }
}
