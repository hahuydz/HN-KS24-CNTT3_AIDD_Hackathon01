package com.eventtix.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "ticket_additions")
public class TicketAddition {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id", nullable = false)
  private TicketOrder order;

  @Column(name = "previous_quantity", nullable = false)
  private int previousQuantity;

  @Column(name = "new_quantity", nullable = false)
  private int newQuantity;

  @Column(name = "added_tickets", nullable = false)
  private int addedTickets;

  @Column(nullable = false)
  private int fee;

  @Column(name = "added_date", nullable = false)
  private LocalDate addedDate;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }

  @JsonIgnore
  public TicketOrder getOrder() { return order; }
  public void setOrder(TicketOrder order) { this.order = order; }
  public Long getOrderId() { return order.getId(); }

  public int getPreviousQuantity() { return previousQuantity; }
  public void setPreviousQuantity(int previousQuantity) { this.previousQuantity = previousQuantity; }

  public int getNewQuantity() { return newQuantity; }
  public void setNewQuantity(int newQuantity) { this.newQuantity = newQuantity; }

  public int getAddedTickets() { return addedTickets; }
  public void setAddedTickets(int addedTickets) { this.addedTickets = addedTickets; }

  public int getFee() { return fee; }
  public void setFee(int fee) { this.fee = fee; }

  public LocalDate getAddedDate() { return addedDate; }
  public void setAddedDate(LocalDate addedDate) { this.addedDate = addedDate; }
}
