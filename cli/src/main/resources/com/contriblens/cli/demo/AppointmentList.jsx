import { useMemo, useState } from "react";

export function AppointmentList({ appointments, onCancel }) {
  const [filter, setFilter] = useState("");
  const visible = useMemo(() => {
    const text = filter.trim().toLowerCase();
    return appointments
      .filter((a) => !text || a.patient.toLowerCase().includes(text))
      .sort((a, b) => a.start.localeCompare(b.start));
  }, [appointments, filter]);

  function cancel(a) {
    if (window.confirm(`Hủy lịch của ${a.patient}?`)) {
      onCancel(a.id);
    }
  }

  return (
    <section className="list">
      <input placeholder="Tìm bệnh nhân" value={filter} onChange={(e) => setFilter(e.target.value)} />
      <ul>
        {visible.map((a) => (
          <li key={a.id}>
            <strong>{a.patient}</strong> {a.start}
            <button onClick={() => cancel(a)}>Hủy</button>
          </li>
        ))}
      </ul>
    </section>
  );
}
