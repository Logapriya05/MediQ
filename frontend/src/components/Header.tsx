import { assets } from '../assets'
import PageTitle from './PageTitle'

export default function Header() {
  return (
    <section aria-label='Welcome' className='flex flex-col md:flex-row flex-wrap bg-gradient-to-br from-primary via-primary to-leaf-dark rounded-lg px-6 md:px-10 lg:px-20'>
      <div className='md:w-1/2 flex flex-col items-start justify-center gap-4 py-10 m-auto md:py-[10vw] md:mb-[-30px]'>
        <PageTitle title='Book trusted doctors' className='text-3xl md:text-4xl lg:text-5xl text-white font-semibold leading-tight'>
          Book Appointment <br /> With Trusted Doctors
        </PageTitle>
        <p className='text-leaf-light font-medium tracking-wide'>Care Today. Healthier Tomorrow.</p>
        <div className='flex flex-col md:flex-row items-center gap-3 text-white text-sm font-light'>
          <img className='w-28' src={assets.group_profiles} alt='' />
          <p>Browse approved doctors, see live availability <br className='hidden sm:block' /> and book a slot that can never be double-booked.</p>
        </div>
        <a href='#speciality' className='flex items-center gap-2 bg-white px-8 py-3 rounded-full text-[#595959] text-sm m-auto md:m-0 hover:scale-105 transition-all duration-300'>
          Book appointment <img className='w-3' src={assets.arrow_icon} alt='' />
        </a>
      </div>
      <div className='md:w-1/2 relative'>
        <img className='w-full md:absolute bottom-0 h-auto rounded-lg' src={assets.header_img} alt='' />
      </div>
    </section>
  )
}
