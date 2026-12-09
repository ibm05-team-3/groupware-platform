import { Navigate, Route, Routes } from 'react-router'
import AppLayout from './components/AppLayout'
import AppointmentPage from './pages/AppointmentPage'
import CommonCodePage from './pages/CommonCodePage'
import DepartmentCodePage from './pages/DepartmentCodePage'
import EmployeeInfoPage from './pages/EmployeeInfoPage'
import GradeCodePage from './pages/GradeCodePage'
import JobCodePage from './pages/JobCodePage'
import MyInfoPage from './pages/MyInfoPage'
import OrgChartPage from './pages/OrgChartPage'
import PositionCodePage from './pages/PositionCodePage'

export default function App() {
  return (
    <Routes>
      <Route element={<AppLayout />}>
        <Route index element={<Navigate to="/hr/employees" replace />} />
        <Route path="/hr/grades" element={<GradeCodePage />} />
        <Route path="/hr/positions" element={<PositionCodePage />} />
        <Route path="/hr/jobs" element={<JobCodePage />} />
        <Route path="/hr/departments" element={<DepartmentCodePage />} />
        <Route path="/hr/common-codes" element={<CommonCodePage />} />
        <Route path="/hr/org-charts" element={<OrgChartPage />} />
        <Route path="/hr/employees" element={<EmployeeInfoPage />} />
        <Route path="/hr/my-info" element={<MyInfoPage />} />
        <Route path="/hr/appointments" element={<AppointmentPage />} />
        <Route path="*" element={<Navigate to="/hr/employees" replace />} />
      </Route>
    </Routes>
  )
}
