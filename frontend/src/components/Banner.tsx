import { Link } from 'react-router-dom'
import { assets } from '../assets'
import { useAuth } from '../auth'

export default function Banner() {
  const { user } = useAuth()
  return (
    <div className='flex bg-gradient-to-r from-primary to-leaf-dark rounded-lg px-6 sm:px-10 md:px-14 lg:px-12 my-20 md:mx-10'>
      <div className='flex-1 py-8 sm:py-10 md:py-16 lg:py-24 lg:pl-5'>
        <h2 className='text-xl sm:text-2xl md:text-3xl lg:text-5xl font-semibold text-white'>
          Book Appointment <span className='block mt-4'>With 100+ Trusted Doctors</span>
        </h2>
        {!user && (
          <Link to='/login' className='inline-block bg-white text-sm sm:text-base text-[#595959] px-8 py-3 rounded-full mt-6 hover:scale-105 transition-all'>
            Create account
          </Link>
        )}
      </div>
      <div className='hidden md:block md:w-1/2 lg:w-[370px] relative'>
        <img className='w-full absolute bottom-0 right-0 max-w-md' src={assets.appointment_img} alt='' />
      </div>
    </div>
  )
}
