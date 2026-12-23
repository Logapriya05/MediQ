import { Route, Routes } from 'react-router-dom'
import { ToastContainer } from 'react-toastify'
import 'react-toastify/dist/ReactToastify.css'
import Navbar from './components/Navbar'
import Footer from './components/Footer'
import WakingBanner from './components/WakingBanner'
import PageTitle, { RouteFocus } from './components/PageTitle'
import RequireRole, { ApprovedDoctor } from './components/RequireRole'
import Home from './pages/Home'
import Doctors from './pages/Doctors'
import Appointment from './pages/Appointment'
import Login from './pages/Login'
import RegisterDoctor from './pages/RegisterDoctor'
import MyAppointments from './pages/MyAppointments'
import AppointmentDetail from './pages/AppointmentDetail'
import MyProfile from './pages/MyProfile'
import About from './pages/About'
import Contact from './pages/Contact'
import Notifications from './pages/Notifications'
import DoctorAppointments from './pages/doctor/DoctorAppointments'
import DoctorSchedule from './pages/doctor/DoctorSchedule'
import DoctorProfile from './pages/doctor/DoctorProfile'
import AdminDashboard from './pages/admin/AdminDashboard'
import AdminDoctors from './pages/admin/AdminDoctors'
import AdminAppointments from './pages/admin/AdminAppointments'
import AdminAudit from './pages/admin/AdminAudit'
import AdminUsers from './pages/admin/AdminUsers'
import AdminSettings from './pages/admin/AdminSettings'
import AdminSystem from './pages/admin/AdminSystem'
import { useAuth } from './auth'

export default function App() {
  const { user } = useAuth()
  return (
    <div className='mx-4 sm:mx-[10%]'>
      <a href='#main' className='sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-2 focus:z-50 focus:bg-white focus:px-4 focus:py-2 focus:rounded'>Skip to content</a>
      <RouteFocus />
      <ToastContainer position='top-right' autoClose={8000} />
      <Navbar />
      <WakingBanner />
      <main id='main' tabIndex={-1}><Routes>
        <Route path='/' element={<Home />} />
        <Route path='/doctors' element={<Doctors />} />
        <Route path='/appointment/:doctorId' element={<Appointment />} />
        <Route path='/login' element={<Login />} />
        <Route path='/doctor/register' element={<RegisterDoctor />} />
        <Route path='/about' element={<About />} />
        <Route path='/contact' element={<Contact />} />
        <Route path='/my-appointments' element={<RequireRole role='PATIENT'><MyAppointments /></RequireRole>} />
        <Route path='/my-appointments/:id' element={<RequireRole role='PATIENT'><AppointmentDetail /></RequireRole>} />
        <Route path='/my-profile' element={<RequireRole role='PATIENT'><MyProfile /></RequireRole>} />
        <Route path='/notifications' element={user ? <Notifications /> : <Login />} />
        <Route path='/doctor/appointments' element={<ApprovedDoctor title='My appointments'><DoctorAppointments /></ApprovedDoctor>} />
        <Route path='/doctor/schedule' element={<ApprovedDoctor title='Schedule'><DoctorSchedule /></ApprovedDoctor>} />
        <Route path='/doctor/profile' element={<RequireRole role='DOCTOR'><DoctorProfile /></RequireRole>} />
        <Route path='/admin' element={<RequireRole role='ADMIN'><AdminDashboard /></RequireRole>} />
        <Route path='/admin/doctors' element={<RequireRole role='ADMIN'><AdminDoctors /></RequireRole>} />
        <Route path='/admin/appointments' element={<RequireRole role='ADMIN'><AdminAppointments /></RequireRole>} />
        <Route path='/admin/users' element={<RequireRole role='ADMIN'><AdminUsers /></RequireRole>} />
        <Route path='/admin/settings' element={<RequireRole role='ADMIN'><AdminSettings /></RequireRole>} />
        <Route path='/admin/audit' element={<RequireRole role='ADMIN'><AdminAudit /></RequireRole>} />
        <Route path='/admin/system' element={<RequireRole role='ADMIN'><AdminSystem /></RequireRole>} />
        <Route path='*' element={<PageTitle title='Page not found' className='py-20 text-center text-zinc-500' />} />
      </Routes></main>
      <Footer />
    </div>
  )
}
