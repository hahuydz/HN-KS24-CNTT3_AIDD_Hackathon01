import { Fragment, useEffect, useState } from "react";
import {
  addTickets,
  cancelOrder,
  createOrder,
  fetchEvents,
  fetchHealth,
  fetchOrderDetails,
  fetchOrders,
  fetchSalesReport,
  payOrder,
} from "./api/ordersApi";

const INITIAL_FORM = {
  eventId: "1",
  customerName: "",
  ticketType: "STANDARD",
  quantity: "1",
};

const STATUS_LABELS = {
  PENDING: "Chờ thanh toán",
  PAID: "Đã thanh toán",
  CANCELLED: "Đã huỷ",
};

const money = (value) => `${Number(value || 0).toLocaleString("vi-VN")} VND`;

export default function App() {
  const [today, setToday] = useState("...");
  const [events, setEvents] = useState([]);
  const [orders, setOrders] = useState([]);
  const [paging, setPaging] = useState({ page: 1, totalPages: 0, totalItems: 0 });
  const [form, setForm] = useState(INITIAL_FORM);
  const [filters, setFilters] = useState({ status: "", ticketType: "", page: 1, size: 10 });
  const [additionQuantities, setAdditionQuantities] = useState({});
  const [historyByOrder, setHistoryByOrder] = useState({});
  const [expandedHistory, setExpandedHistory] = useState({});
  const [discountCodes, setDiscountCodes] = useState({});
  const [reportFilters, setReportFilters] = useState({ from: "", to: "" });
  const [salesReport, setSalesReport] = useState(null);
  const [banner, setBanner] = useState(null);

  async function refreshList(nextFilters = filters) {
    try {
      const [healthData, ordersData] = await Promise.all([fetchHealth(), fetchOrders(nextFilters)]);
      setToday(healthData.today);
      setOrders(ordersData.orders);
      setPaging({ page: ordersData.page, totalPages: ordersData.totalPages, totalItems: ordersData.totalItems });
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  useEffect(() => {
    refreshList();
    fetchEvents()
      .then((data) => setEvents(data.events))
      .catch((err) => setBanner({ type: "err", text: err.message }));
  }, []);

  async function handleCreate(event) {
    event.preventDefault();
    try {
      const data = await createOrder({ ...form, eventId: Number(form.eventId), quantity: Number(form.quantity) });
      setBanner({ type: "ok", text: `Đã tạo đơn #${data.order.id}` });
      setForm(INITIAL_FORM);
      await refreshList();
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handleCancel(order) {
    if (!window.confirm(`Bạn có chắc muốn huỷ đơn #${order.id}?`)) {
      return;
    }

    try {
      await cancelOrder(order.id);
      setBanner({ type: "ok", text: `Đã huỷ đơn #${order.id}` });
      await refreshList();
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handleAddTickets(event, order) {
    event.preventDefault();
    try {
      const addedTickets = Number(additionQuantities[order.id] ?? 1);
      const data = await addTickets(order.id, addedTickets);
      setHistoryByOrder((current) => ({ ...current, [order.id]: data.history }));
      setExpandedHistory((current) => ({ ...current, [order.id]: true }));
      setBanner({ type: "ok", text: `Đã thêm ${addedTickets} vé vào đơn #${order.id}, phí ${money(data.fee)}` });
      await refreshList();
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handleToggleHistory(orderId) {
    if (expandedHistory[orderId]) {
      setExpandedHistory((current) => ({ ...current, [orderId]: false }));
      return;
    }

    try {
      const data = await fetchOrderDetails(orderId);
      setHistoryByOrder((current) => ({ ...current, [orderId]: data.history }));
      setExpandedHistory((current) => ({ ...current, [orderId]: true }));
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handlePay(event, order) {
    event.preventDefault();
    try {
      const discountCode = discountCodes[order.id] ?? "";
      await payOrder(order.id, discountCode);
      setBanner({ type: "ok", text: `Đã thanh toán đơn #${order.id}` });
      await refreshList();
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handleSalesReport(event) {
    event.preventDefault();
    try {
      const report = await fetchSalesReport(reportFilters);
      setSalesReport(report);
      setBanner(null);
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  function changeFilter(field, value) {
    const next = { ...filters, [field]: value, page: field === "page" ? value : 1 };
    setFilters(next);
    refreshList(next);
  }

  return (
    <div>
      <h1>EventTix</h1>
      <div className="meta">Quản lý đơn vé sự kiện · Ngày hệ thống: {today}</div>

      {banner && <div className={`banner ${banner.type}`}>{banner.text}</div>}

      <div className="card">
        <h3>Tạo đơn vé</h3>
        <form className="form-grid" onSubmit={handleCreate}>
          <select value={form.eventId} onChange={(e) => setForm({ ...form, eventId: e.target.value })}>
            {events.map((item) => (
              <option key={item.id} value={item.id}>
                {item.name} ({item.eventDate})
              </option>
            ))}
          </select>
          <input
            placeholder="Tên khách"
            value={form.customerName}
            onChange={(e) => setForm({ ...form, customerName: e.target.value })}
          />
          <span />
          <select value={form.ticketType} onChange={(e) => setForm({ ...form, ticketType: e.target.value })}>
            <option value="STANDARD">STANDARD</option>
            <option value="VIP">VIP</option>
          </select>
          <label>
            Số vé <input type="number" min="1" max="6" value={form.quantity} onChange={(e) => setForm({ ...form, quantity: e.target.value })} />
          </label>
          <button type="submit">Tạo đơn</button>
        </form>
      </div>

      <div className="card">
        <div className="filter-row">
          <select value={filters.status} onChange={(e) => changeFilter("status", e.target.value)}>
            <option value="">Tất cả trạng thái</option>
            {Object.entries(STATUS_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </select>
          <select value={filters.ticketType} onChange={(e) => changeFilter("ticketType", e.target.value)}>
            <option value="">Tất cả loại vé</option>
            <option value="STANDARD">STANDARD</option>
            <option value="VIP">VIP</option>
          </select>
          <label>
            Số đơn mỗi trang{" "}
            <select value={filters.size} onChange={(e) => changeFilter("size", Number(e.target.value))}>
              <option value={5}>5</option>
              <option value={10}>10</option>
              <option value={20}>20</option>
            </select>
          </label>
        </div>
        <table>
          <thead>
            <tr>
              <th>ID</th><th>Sự kiện</th><th>Ngày</th><th>Khách</th><th>Loại vé</th><th>Số vé</th><th>Tạm tính</th><th>Trạng thái</th><th>Thao tác</th>
            </tr>
          </thead>
          <tbody>
            {orders.map((order) => (
              <Fragment key={order.id}>
              <tr key={order.id}>
                <td>{order.id}</td>
                <td>{order.event?.name}</td>
                <td>{order.event?.eventDate}</td>
                <td>{order.customerName}</td>
                <td>{order.ticketType}</td>
                <td>{order.quantity}</td>
                <td>{money(order.ticketAmount + order.addedFee)}</td>
                <td>{STATUS_LABELS[order.status] || order.status}</td>
                <td>
                  <form className="addition-form" onSubmit={(event) => handleAddTickets(event, order)}>
                    <input
                      aria-label={`Số vé thêm cho đơn ${order.id}`}
                      type="number"
                      min="1"
                      max="6"
                      step="1"
                      disabled={order.status !== "PENDING" || order.addCount >= 2 || order.event?.eventDate <= today}
                      value={additionQuantities[order.id] ?? 1}
                      onChange={(event) =>
                        setAdditionQuantities((current) => ({ ...current, [order.id]: event.target.value }))
                      }
                    />
                    <button
                      type="submit"
                      disabled={order.status !== "PENDING" || order.addCount >= 2 || order.event?.eventDate <= today}
                    >
                      Thêm vé
                    </button>
                  </form>
                  <form className="addition-form" onSubmit={(event) => handlePay(event, order)}>
                    <input
                      aria-label={`Mã giảm giá cho đơn ${order.id}`}
                      placeholder="Mã giảm giá"
                      value={discountCodes[order.id] ?? ""}
                      disabled={order.status !== "PENDING" || order.event?.eventDate < today}
                      onChange={(event) =>
                        setDiscountCodes((current) => ({ ...current, [order.id]: event.target.value }))
                      }
                    />
                    <button
                      type="submit"
                      disabled={order.status !== "PENDING" || order.event?.eventDate < today}
                    >
                      Thanh toán
                    </button>
                  </form>
                  <button className="secondary" onClick={() => handleToggleHistory(order.id)}>
                    {expandedHistory[order.id] ? "Ẩn lịch sử" : "Lịch sử"}
                  </button>
                </td>
              </tr>
              {expandedHistory[order.id] && (
                <tr key={`${order.id}-history`}>
                  <td colSpan="9">
                    {historyByOrder[order.id]?.length ? (
                      <ul className="addition-history">
                        {historyByOrder[order.id].map((addition) => (
                          <li key={addition.id}>
                            {addition.addedDate}: {addition.previousQuantity} → {addition.newQuantity} vé
                            (thêm {addition.addedTickets}), phí {money(addition.fee)}
                          </li>
                        ))}
                      </ul>
                    ) : (
                      <span>Đơn chưa có lịch sử thêm vé.</span>
                    )}
                  </td>
                </tr>
              )}
              </Fragment>
            ))}
          </tbody>
        </table>
        <div className="filter-row pager">
          <button className="secondary" disabled={paging.page <= 1} onClick={() => changeFilter("page", paging.page - 1)}>
            Trang trước
          </button>
          <span>
            Trang {paging.page}/{paging.totalPages} · {paging.totalItems} đơn
          </span>
          <button className="secondary" disabled={paging.page >= paging.totalPages} onClick={() => changeFilter("page", paging.page + 1)}>
            Trang sau
          </button>
        </div>
      </div>

      <div className="card">
        <h3>Báo cáo bán vé</h3>
        <form className="filter-row report-form" onSubmit={handleSalesReport}>
          <label>
            Từ ngày{" "}
            <input
              type="date"
              required
              value={reportFilters.from}
              onChange={(event) => setReportFilters((current) => ({ ...current, from: event.target.value }))}
            />
          </label>
          <label>
            Đến ngày{" "}
            <input
              type="date"
              required
              value={reportFilters.to}
              onChange={(event) => setReportFilters((current) => ({ ...current, to: event.target.value }))}
            />
          </label>
          <button type="submit">Xem báo cáo</button>
        </form>
        {salesReport && (
          <div className="report-summary">
            <span>Khoảng ngày: {salesReport.from} – {salesReport.to}</span>
            <span>Đơn đã thanh toán: {salesReport.totalOrders}</span>
            <span>Đơn dùng mã: {salesReport.discountedOrders} ({salesReport.discountUsageRate}%)</span>
            <span>Doanh thu: {money(salesReport.totalRevenue)}</span>
          </div>
        )}
      </div>
    </div>
  );
}
