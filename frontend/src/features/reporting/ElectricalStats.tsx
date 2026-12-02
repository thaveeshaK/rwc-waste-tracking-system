import { useState } from 'react'
import type { FormEvent } from 'react'
import { errorMessage } from '../../api/client'
import { operationalDate } from '../../utils/decimal'
import { download } from './api'

type PeriodType = 'CALENDAR_YEAR' | 'FINANCIAL_YEAR'

function currentYear(periodType: PeriodType) {
  const today = operationalDate()
  const year = Number(today.slice(0, 4))
  return year - (periodType === 'FINANCIAL_YEAR' && Number(today.slice(5, 7)) < 7 ? 1 : 0)
}

function financialYear(year: number) {
  return `${String(year).padStart(4, '0')}-${String((year + 1) % 100).padStart(2, '0')}`
}

export function ElectricalStats() {
  const [periodType, setPeriodType] = useState<PeriodType>('FINANCIAL_YEAR')
  const [year, setYear] = useState(() => financialYear(currentYear('FINANCIAL_YEAR')))
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const financial = periodType === 'FINANCIAL_YEAR'
  const startYear = Number(financial ? year.slice(0, 4) : year)
  const validYear = Number.isInteger(startYear) && startYear >= 1 && startYear <= 9998

  function changePeriod(type: PeriodType) {
    const selectedYear = validYear && startYear !== currentYear(periodType) ? startYear : currentYear(type)
    setYear(type === 'FINANCIAL_YEAR' ? financialYear(selectedYear) : String(selectedYear))
    setPeriodType(type)
    setError('')
  }

  async function exportStats(event: FormEvent) {
    event.preventDefault()
    if (loading) return
    if (financial && (!validYear || year !== financialYear(startYear))) {
      setError(`Enter a financial year in YYYY-YY format, such as ${financialYear(currentYear(periodType))}.`)
      return
    }
    setLoading(true)
    setError('')
    try {
      const params = new URLSearchParams({ periodType, year: String(startYear) })
      await download('/api/admin/reports/electrical-stats?' + params)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setLoading(false)
    }
  }

  return <section className="panel report-section" aria-labelledby="electrical-stats-heading">
    <h3 id="electrical-stats-heading">Electrical Stats</h3>
    <form onSubmit={exportStats}>
      <div className="electrical-stats-controls">
        <label>Period type<select value={periodType} onChange={e => changePeriod(e.target.value as PeriodType)}>
          <option value="CALENDAR_YEAR">Calendar year</option>
          <option value="FINANCIAL_YEAR">Financial year</option>
        </select></label>
        <label>{financial ? 'Financial year' : 'Year'}
          <input type={financial ? 'text' : 'number'} required
            {...(financial ? { maxLength: 7, placeholder: 'YYYY-YY' } : { min: 1, max: 9998 })}
            value={year} onChange={e => setYear(e.target.value)}/>
        </label>
        <button type="submit" className="secondary" disabled={loading}>
          {loading ? 'Downloading Electrical Stats…' : 'Download Electrical Stats'}
        </button>
      </div>
    </form>
    <p className="hint">Electrical containers saved as Other are excluded from the Crates, Pallets and Combined counts.</p>
    {error && <p className="notice error" role="alert">{error}</p>}
  </section>
}
