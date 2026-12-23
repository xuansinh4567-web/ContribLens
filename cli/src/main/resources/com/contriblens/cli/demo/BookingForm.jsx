import { useEffect, useState } from "react";

export function BookingForm({ doctors, api, onBooked }) {
  const [doctor, setDoctor] = useState(doctors[0]);
  const [day, setDay] = useState("");
  const [slots, setSlots] = useState([]);
  const [error, setError] = useState(null);

  useEffect(() => {
    if (!day) {
      return;
    }
    let stale = false;
    api.freeSlots(doctor, day).then((found) => {
      if (!stale) {
        setSlots(found);
        setError(found.length === 0 ? "Ngày này đã kín lịch" : null);
      }
    });
    return () => {
      stale = true;
    };
  }, [doctor, day]);

  async function book(slot) {
    try {
      const created = await api.book(doctor, day, slot);
      onBooked(created);
    } catch (e) {
      setError(e.message);
    }
  }

  return (
    <form className="booking">
      <label>
        Bác sĩ
        <select value={doctor} onChange={(e) => setDoctor(e.target.value)}>
          {doctors.map((d) => (
            <option key={d}>{d}</option>
          ))}
        </select>
      </label>
      <label>
        Ngày khám
        <input type="date" value={day} onChange={(e) => setDay(e.target.value)} />
      </label>
      <div className="slots">
        {slots.map((slot) => (
          <button key={slot} type="button" onClick={() => book(slot)}>
            {slot}
          </button>
        ))}
      </div>
      {error && <p className="error">{error}</p>}
    </form>
  );
}
