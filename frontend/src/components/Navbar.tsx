import { useEffect, useRef, useState } from 'react'
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom'
import { assets } from '../assets'
import { useAuth } from '../auth'
import { useFocusTrap } from '../useFocusTrap'
import Logo from './Logo'

type Item = { to: string; label: string }

const publicLinks: Item[] = [
  { to: '/', label: 'HOME' },
  { to: '/doctors', label: 'ALL DOCTORS' },
  { to: '/about', label: 'ABOUT' },
  { to: '/contact', label: 'CONTACT' },
]
const doctorLinks: Item[] = [
  { to: '/doctor/appointments', label: 'MY APPOINTMENTS' },
  { to: '/doctor/schedule', label: 'SCHEDULE' },
  { to: '/doctor/profile', label: 'PROFILE' },
]
const adminLinks: Item[] = [
  { to: '/admin', label: 'DASHBOARD' },
  { to: '/admin/doctors', label: 'DOCTORS' },
  { to: '/admin/appointments', label: 'APPOINTMENTS' },
  { to: '/admin/users', label: 'USERS' },
  { to: '/admin/settings', label: 'SETTINGS' },
  { to: '/admin/audit', label: 'AUDIT LOG' },
  { to: '/admin/system', label: 'SYSTEM' },
]

export default function Navbar() {
  const { user } = useAuth()
  const [showMenu, setShowMenu] = useState(false)
  const links = user?.role === 'DOCTOR' ? doctorLinks : user?.role === 'ADMIN' ? adminLinks : publicLinks

  return (
    <header className='flex items-center justify-between text-sm py-4 mb-5 border-b border-b-[#ADADAD]'>
      <Link to='/' aria-label='MediQ home'><Logo className='h-12 sm:h-14 w-auto' /></Link>
      <nav aria-label='Main' className='hidden md:block'>
        <ul className='flex items-start gap-5 font-medium'>
          {links.map(l => (
            <li key={l.to}>
              <NavLink to={l.to} end={l.to === '/' || l.to === '/admin'} className='block'>
                <span className='block py-1'>{l.label}</span>
                <span className='marker h-0.5 bg-primary w-3/5 m-auto hidden' />
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>

      <div className='flex items-center gap-4'>
        {user ? <AccountMenu name={user.fullName.split(' ')[0]} patient={user.role === 'PATIENT'} /> : (
          <Link to='/login' className='bg-primary text-white px-8 py-3 rounded-full font-light hidden md:block hover:bg-primary-dark'>Create account</Link>
        )}
        <button onClick={() => setShowMenu(true)} aria-label='Open menu' aria-expanded={showMenu} className='md:hidden p-1'><img className='w-6' src={assets.menu_icon} alt='' /></button>
        {showMenu && <PhoneMenu links={user ? links : [...links, { to: '/login', label: 'LOGIN' }]} onClose={() => setShowMenu(false)} />}
      </div>
    </header>
  )
}

function AccountMenu({ name, patient }: { name: string; patient: boolean }) {
  const { logout } = useAuth()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const [open, setOpen] = useState(false)
  const button = useRef<HTMLButtonElement>(null)
  useEffect(() => setOpen(false), [pathname])

  return (
    <div className='relative' onBlur={e => { if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false) }}
         onKeyDown={e => { if (e.key === 'Escape' && open) { setOpen(false); button.current?.focus() } }}>
      <button ref={button} aria-expanded={open} aria-controls='account-menu' className='flex items-center gap-2' onClick={() => setOpen(!open)}>
        <img className='w-8 rounded-full' src={assets.profile_pic} alt='' />
        <span className='sr-only sm:not-sr-only text-zinc-700'>{name}</span><span className='sr-only'> account menu</span>
        <img className='w-2.5' src={assets.dropdown_icon} alt='' />
      </button>
      <ul id='account-menu' hidden={!open}
          className={`${open ? 'flex' : 'hidden'} absolute top-full right-0 mt-3 text-base font-medium text-gray-600 z-20 min-w-48 bg-gray-50 rounded flex-col gap-4 p-4 shadow`}>
        {patient && <>
          <li><Link to='/my-profile' className='hover:text-black'>My Profile</Link></li>
          <li><Link to='/my-appointments' className='hover:text-black'>My Appointments</Link></li>
        </>}
        <li><Link to='/notifications' className='hover:text-black'>Notifications</Link></li>
        <li><button onClick={() => { logout(); navigate('/login') }} className='hover:text-black'>Logout</button></li>
      </ul>
    </div>
  )
}

function PhoneMenu({ links, onClose }: { links: Item[]; onClose: () => void }) {
  const box = useRef<HTMLDivElement>(null)
  useFocusTrap(box, onClose)
  return (
    <div ref={box} tabIndex={-1} role='dialog' aria-modal='true' aria-label='Menu' className='md:hidden fixed inset-0 z-30 overflow-y-auto bg-white'>
      <div className='flex items-center justify-between px-5 py-6'>
        <Logo className='h-11 w-auto' />
        <button onClick={onClose} aria-label='Close menu'><img src={assets.cross_icon} className='w-7' alt='' /></button>
      </div>
      <nav aria-label='Main'>
        <ul className='flex flex-col items-center gap-2 mt-5 px-5 text-lg font-medium'>
          {links.map(l => (
            <li key={l.to}><NavLink onClick={onClose} to={l.to} end className='phone-link block px-4 py-2 rounded'>{l.label}</NavLink></li>
          ))}
        </ul>
      </nav>
    </div>
  )
}
