import { useState } from 'react'
import { NavLink, useNavigate } from 'react-router-dom'
import { assets } from '../assets'
import { useAuth } from '../auth'
import Logo from './Logo'

type Link = { to: string; label: string }

const publicLinks: Link[] = [
  { to: '/', label: 'HOME' },
  { to: '/doctors', label: 'ALL DOCTORS' },
  { to: '/about', label: 'ABOUT' },
  { to: '/contact', label: 'CONTACT' },
]
const doctorLinks: Link[] = [
  { to: '/doctor/appointments', label: 'MY APPOINTMENTS' },
  { to: '/doctor/schedule', label: 'SCHEDULE' },
  { to: '/doctor/profile', label: 'PROFILE' },
]
const adminLinks: Link[] = [
  { to: '/admin', label: 'DASHBOARD' },
  { to: '/admin/doctors', label: 'DOCTORS' },
  { to: '/admin/appointments', label: 'APPOINTMENTS' },
  { to: '/admin/users', label: 'USERS' },
  { to: '/admin/settings', label: 'SETTINGS' },
  { to: '/admin/audit', label: 'AUDIT LOG' },
  { to: '/admin/system', label: 'SYSTEM' },
]

export default function Navbar() {
  const navigate = useNavigate()
  const { user, logout } = useAuth()
  const [showMenu, setShowMenu] = useState(false)
  const links = user?.role === 'DOCTOR' ? doctorLinks : user?.role === 'ADMIN' ? adminLinks : publicLinks

  const doLogout = () => { logout(); navigate('/login') }

  return (
    <div className='flex items-center justify-between text-sm py-4 mb-5 border-b border-b-[#ADADAD]'>
      <button onClick={() => navigate('/')} aria-label='MediQ home'><Logo className='h-12 sm:h-14 w-auto' /></button>
      <ul className='md:flex items-start gap-5 font-medium hidden'>
        {links.map(l => (
          <NavLink key={l.to} to={l.to} end={l.to === '/' || l.to === '/admin'}>
            <li className='py-1'>{l.label}</li>
            <hr className='border-none outline-none h-0.5 bg-primary w-3/5 m-auto hidden' />
          </NavLink>
        ))}
      </ul>

      <div className='flex items-center gap-4'>
        {user ? (
          <div className='group relative'>
            <button aria-label='Account menu' className='flex items-center gap-2'>
              <img className='w-8 rounded-full' src={assets.profile_pic} alt='' />
              <span className='hidden sm:inline text-zinc-700'>{user.fullName.split(' ')[0]}</span>
              <img className='w-2.5' src={assets.dropdown_icon} alt='' />
            </button>
            <div className='absolute top-full right-0 pt-3 text-base font-medium text-gray-600 z-20 hidden group-hover:block group-focus-within:block'>
              <div className='min-w-48 bg-gray-50 rounded flex flex-col gap-4 p-4 shadow'>
                {user.role === 'PATIENT' && <>
                  <button onClick={() => navigate('/my-profile')} className='text-left hover:text-black'>My Profile</button>
                  <button onClick={() => navigate('/my-appointments')} className='text-left hover:text-black'>My Appointments</button>
                </>}
                <button onClick={() => navigate('/notifications')} className='text-left hover:text-black'>Notifications</button>
                <button onClick={doLogout} className='text-left hover:text-black'>Logout</button>
              </div>
            </div>
          </div>
        ) : (
          <button onClick={() => navigate('/login')} className='bg-primary text-white px-8 py-3 rounded-full font-light hidden md:block hover:bg-primary-dark'>
            Create account
          </button>
        )}
        <button onClick={() => setShowMenu(true)} aria-label='Open menu' className='md:hidden'><img className='w-6' src={assets.menu_icon} alt='' /></button>

        <div className={`md:hidden ${showMenu ? 'fixed w-full' : 'invisible h-0 w-0'} right-0 top-0 bottom-0 z-20 overflow-hidden bg-white transition-all`}>
          <div className='flex items-center justify-between px-5 py-6'>
            <Logo className='h-11 w-auto' />
            <button onClick={() => setShowMenu(false)} aria-label='Close menu'><img src={assets.cross_icon} className='w-7' alt='' /></button>
          </div>
          <ul className='flex flex-col items-center gap-2 mt-5 px-5 text-lg font-medium'>
            {links.map(l => (
              <NavLink key={l.to} onClick={() => setShowMenu(false)} to={l.to} end>
                <p className='px-4 py-2 rounded inline-block'>{l.label}</p>
              </NavLink>
            ))}
            {!user && <NavLink onClick={() => setShowMenu(false)} to='/login'><p className='px-4 py-2 rounded inline-block'>LOGIN</p></NavLink>}
          </ul>
        </div>
      </div>
    </div>
  )
}
